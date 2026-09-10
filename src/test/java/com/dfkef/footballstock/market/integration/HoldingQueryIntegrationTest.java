package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.dfkef.footballstock.market.service.HoldingQueryService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/** 보유 합계·상세·오늘 경기 조회가 실제 MySQL 관계를 따라 동작하는지 검증한다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        HoldingQueryService.class,
        HoldingQueryIntegrationTest.TestClockConfig.class
})
@Testcontainers
class HoldingQueryIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-08-26T12:00:00Z");
    private static final long MEMBER_ID = 10L;
    private static final long OTHER_MEMBER_ID = 20L;
    private static final long HAALAND_ID = 1L;
    private static final long FODEN_ID = 2L;
    private static final long ZERO_HOLDING_PLAYER_ID = 3L;
    private static final long OTHER_MEMBER_PLAYER_ID = 4L;

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private HoldingQueryService holdingQueryService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        insertMember(MEMBER_ID, "gunho@example.com", "Gunho");
        insertMember(OTHER_MEMBER_ID, "other@example.com", "Other");

        insertPlayer(HAALAND_ID, "Erling Haaland", 5_000L);
        insertPlayer(FODEN_ID, "Phil Foden", 2_000L);
        insertPlayer(ZERO_HOLDING_PLAYER_ID, "Bukayo Saka", 3_000L);
        insertPlayer(OTHER_MEMBER_PLAYER_ID, "Lamine Yamal", 4_000L);

        insertHolding(MEMBER_ID, HAALAND_ID, 10L, 5L, 75_000_000L);
        insertHolding(MEMBER_ID, FODEN_ID, 4L, 1L, 8_000_000L);
        insertHolding(MEMBER_ID, ZERO_HOLDING_PLAYER_ID, 0L, 0L, 0L);
        insertHolding(OTHER_MEMBER_ID, OTHER_MEMBER_PLAYER_ID, 8L, 0L, 32_000_000L);
    }

    @Test
    @DisplayName("전체 합계는 예약 수량까지 포함한 종목별 평가금액과 평가손익의 합이다")
    void calculatesPortfolioTotalsFromOwnedHoldings() {
        Object portfolio = invoke("getMyPortfolio", new Class<?>[]{long.class}, MEMBER_ID);

        assertEquals(2, readList(portfolio, "holdings").size());
        assertEquals(85_000_000L, readLong(portfolio, "totalMarketValueUnit"));
        assertEquals(2_000_000L, readLong(portfolio, "totalUnrealizedPnlUnit"));
    }

    @Test
    @DisplayName("종목 상세는 예약 포함 수량·평단과 가입 이후 해당 선수에게 받은 배당만 반환한다")
    void providesHoldingDetailAndMemberPlayerDividendTotal() {
        insertDividend("member-player-dividend", MEMBER_ID, HAALAND_ID, 120_000L);
        insertDividend("other-member-dividend", OTHER_MEMBER_ID, HAALAND_ID, 90_000L);
        insertDividend("other-player-dividend", MEMBER_ID, FODEN_ID, 40_000L);

        Object detail = invoke(
                "getMyHolding",
                new Class<?>[]{long.class, long.class},
                MEMBER_ID,
                HAALAND_ID
        );

        assertEquals(HAALAND_ID, readLong(detail, "playerId"));
        assertEquals(10L, readLong(detail, "quantity"));
        assertEquals(5L, readLong(detail, "lockedQuantity"));
        assertEquals(5_000_000L, readLong(detail, "averagePriceUnit"));
        assertEquals(120_000L, readLong(detail, "cumulativeDividendUnit"));
    }

    @Test
    @DisplayName("오늘 경기 보유 종목은 보유 회원과 UTC 날짜로 거르고 같은 경기는 하나로 묶는다")
    void groupsTodayHeldPlayersByFixture() {
        insertFixture(700L, "today", Instant.parse("2026-08-26T19:00:00Z"));
        insertFixture(701L, "tomorrow", Instant.parse("2026-08-27T19:00:00Z"));

        insertFixturePlayer(700L, HAALAND_ID, "HOME", 50L);
        insertFixturePlayer(700L, FODEN_ID, "HOME", 50L);
        insertFixturePlayer(700L, ZERO_HOLDING_PLAYER_ID, "AWAY", 40L);
        insertFixturePlayer(700L, OTHER_MEMBER_PLAYER_ID, "AWAY", 40L);
        insertFixturePlayer(701L, HAALAND_ID, "HOME", 50L);

        List<?> fixtures = (List<?>) invoke(
                "getTodayHoldingFixtures",
                new Class<?>[]{long.class},
                MEMBER_ID
        );

        assertEquals(1, fixtures.size());
        Object fixture = fixtures.getFirst();
        assertEquals(700L, readLong(fixture, "fixtureId"));
        assertEquals(
                List.of(HAALAND_ID, FODEN_ID),
                readList(fixture, "players").stream()
                        .map(player -> readLong(player, "playerId"))
                        .sorted()
                        .toList()
        );
    }

    private Object invoke(String methodName, Class<?>[] parameterTypes, Object... arguments) {
        try {
            Method method = HoldingQueryService.class.getMethod(methodName, parameterTypes);
            return method.invoke(holdingQueryService, arguments);
        } catch (ReflectiveOperationException exception) {
            Throwable cause = exception instanceof InvocationTargetException
                    ? ((InvocationTargetException) exception).getTargetException()
                    : exception;
            throw new AssertionError(methodName + " 조회 계약이 필요합니다", cause);
        }
    }

    private long readLong(Object target, String property) {
        Object value = readProperty(target, property);
        assertNotNull(value, property + " 값이 필요합니다");
        return ((Number) value).longValue();
    }

    private List<?> readList(Object target, String property) {
        return (List<?>) readProperty(target, property);
    }

    private Object readProperty(Object target, String property) {
        try {
            return target.getClass().getMethod(property).invoke(target);
        } catch (NoSuchMethodException ignored) {
            try {
                String getter = "get" + Character.toUpperCase(property.charAt(0))
                        + property.substring(1);
                return target.getClass().getMethod(getter).invoke(target);
            } catch (ReflectiveOperationException exception) {
                throw new AssertionError(property + " 응답 필드가 필요합니다", exception);
            }
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(property + " 응답 필드를 읽을 수 없습니다", exception);
        }
    }

    private void insertMember(long memberId, String email, String nickname) {
        jdbcTemplate.update(
                """
                INSERT INTO member
                    (id, email, password_hash, nickname, role, created_at)
                VALUES (?, ?, 'encoded-password', ?, 'USER', ?)
                """,
                memberId,
                email,
                nickname,
                Timestamp.from(NOW.minusSeconds(30L * 86_400L))
        );
    }

    private void insertPlayer(long playerId, String name, long listingPricePt) {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, external_player_id, name, photo_url, team, position,
                     market_value_eur_m, listing_price, total_shares,
                     es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, ?, ?, NULL, 'Manchester City', 'FW',
                        100, ?, 10000, 10000, 4000, 'MEDIUM', 'LISTED', ?)
                """,
                playerId,
                10_000L + playerId,
                name,
                listingPricePt,
                Timestamp.from(NOW.minusSeconds(20L * 86_400L))
        );
    }

    private void insertHolding(
            long memberId,
            long playerId,
            long quantity,
            long lockedQuantity,
            long totalCostUnit
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO holding
                    (member_id, player_id, quantity, locked_quantity, total_cost, version)
                VALUES (?, ?, ?, ?, ?, 0)
                """,
                memberId,
                playerId,
                quantity,
                lockedQuantity,
                totalCostUnit
        );
    }

    private void insertDividend(
            String groupId,
            long memberId,
            long playerId,
            long cashDeltaUnit
    ) {
        insertAccountEntry(groupId, "USER", memberId, playerId, cashDeltaUnit);
        insertAccountEntry(groupId, "BONUS_POOL", null, playerId, -cashDeltaUnit);
    }

    private void insertAccountEntry(
            String groupId,
            String accountType,
            Long memberId,
            long playerId,
            long cashDeltaUnit
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO account_transaction
                    (group_id, account_type, member_id, player_id,
                     cash_delta, share_delta, reason, ref_id, created_at)
                VALUES (?, ?, ?, ?, ?, 0, 'DIVIDEND', 700, ?)
                """,
                groupId,
                accountType,
                memberId,
                playerId,
                cashDeltaUnit,
                Timestamp.from(NOW.minusSeconds(86_400L))
        );
    }

    private void insertFixture(long fixtureId, String externalFixtureId, Instant kickoffAt) {
        jdbcTemplate.update(
                """
                INSERT INTO fixture
                    (id, provider, external_fixture_id, competition,
                     home_team, away_team, kickoff_at, status, finished_at)
                VALUES (?, 'API_FOOTBALL', ?, 'Premier League',
                        'Manchester City', 'Arsenal', ?, 'SCHEDULED', NULL)
                """,
                fixtureId,
                externalFixtureId,
                Timestamp.from(kickoffAt)
        );
    }

    private void insertFixturePlayer(
            long fixtureId,
            long playerId,
            String teamSide,
            long externalTeamId
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO fixture_listed_player
                    (fixture_id, player_id, team_side, external_team_id)
                VALUES (?, ?, ?, ?)
                """,
                fixtureId,
                playerId,
                teamSide,
                externalTeamId
        );
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
