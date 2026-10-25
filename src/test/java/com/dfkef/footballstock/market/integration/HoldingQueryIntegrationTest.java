package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.market.service.HoldingQueryService;
import com.dfkef.footballstock.market.dto.HoldingQueryResponse;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/** 보유 합계·상세·오늘 경기 조회가 실제 MySQL 관계를 따라 동작하는지 검증한다. */
@DataJpaTest
@ActiveProfiles("test")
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
        jdbcTemplate.update("""
                INSERT INTO team (api_football_team_id, name, national, logo_img_url)
                VALUES (50, 'Manchester City', FALSE, 'https://example.com/city.png')
                """);
        jdbcTemplate.update("UPDATE player SET external_team_id = 50 WHERE id = ?", HAALAND_ID);
        HoldingQueryResponse.Portfolio portfolio = holdingQueryService.getMyPortfolio(MEMBER_ID);

        JsonMapper mapper = JsonMapper.builder().build();
        for (HoldingQueryResponse.Holding holding : portfolio.holdings()) {
            tools.jackson.databind.JsonNode json = mapper.readTree(mapper.writeValueAsString(holding));
            assertTrue(json.has("teamLogoUrl"));
            if (holding.playerId() == HAALAND_ID) {
                assertEquals("https://example.com/city.png", json.path("teamLogoUrl").asString());
            } else {
                assertTrue(json.path("teamLogoUrl").isNull());
            }
        }

        assertEquals(2, portfolio.holdings().size());
        assertEquals(85_000_000L, portfolio.totalMarketValueUnit());
        assertEquals(2_000_000L, portfolio.totalUnrealizedPnlUnit());
    }

    @Test
    @DisplayName("종목 상세는 예약 포함 수량·평단과 가입 이후 해당 선수에게 받은 배당만 반환한다")
    void providesHoldingDetailAndMemberPlayerDividendTotal() {
        insertDividend("member-player-dividend", MEMBER_ID, HAALAND_ID, 120_000L);
        insertDividend("other-member-dividend", OTHER_MEMBER_ID, HAALAND_ID, 90_000L);
        insertDividend("other-player-dividend", MEMBER_ID, FODEN_ID, 40_000L);

        HoldingQueryResponse.Holding detail = holdingQueryService.getMyHolding(MEMBER_ID, HAALAND_ID);

        assertEquals(HAALAND_ID, detail.playerId());
        assertEquals(10L, detail.quantity());
        assertEquals(5L, detail.lockedQuantity());
        assertEquals(5_000_000L, detail.averagePriceUnit());
        assertEquals(120_000L, detail.cumulativeDividendUnit());
    }

    @ParameterizedTest
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLEMENT_CANCELED", "SETTLED"})
    @DisplayName("누적 배당은 임시·보류·취소·확정 주당액과 무관하게 실제 지급 거래 기록만 합산한다")
    void cumulativeDividendUsesCashLedgerInsteadOfPayoutEstimates(FixtureStatus status) {
        // 배당 주당액과 현재 보유 수량으로 재계산한 값은 실제 지급 거래 기록과 다르게 준비한다.
        insertFixture(700L, "paid-dividend", NOW.minusSeconds(3L * 86_400L));
        insertFixture(701L, "provisional-dividend", NOW.minusSeconds(2L * 86_400L));
        jdbcTemplate.update("UPDATE fixture SET status = 'SETTLED', finished_at = ? WHERE id = 700",
                utcTimestamp(NOW.minusSeconds(3L * 86_400L - 7_200L)));
        jdbcTemplate.update("UPDATE fixture SET status = ?, finished_at = ? WHERE id = 701",
                status.name(), utcTimestamp(NOW.minusSeconds(2L * 86_400L - 7_200L)));
        jdbcTemplate.update("""
                INSERT INTO dividend_payout
                    (fixture_id, player_id, stat_score_milli, per_share_amount, settled_at)
                VALUES (700, ?, 10000, 8000, ?), (701, ?, 20000, 400000, ?)
                """, HAALAND_ID, utcTimestamp(NOW.minusSeconds(86_400)),
                HAALAND_ID, status == FixtureStatus.SETTLED ? utcTimestamp(NOW.minusSeconds(60)) : null);
        insertDividend("member-player-first", MEMBER_ID, HAALAND_ID, 120_000L);
        insertDividend("member-player-second", MEMBER_ID, HAALAND_ID, 30_000L);
        insertDividend("other-member", OTHER_MEMBER_ID, HAALAND_ID, 90_000L);
        insertDividend("other-player", MEMBER_ID, FODEN_ID, 40_000L);

        HoldingQueryResponse.Holding detail = holdingQueryService.getMyHolding(MEMBER_ID, HAALAND_ID);
        HoldingQueryResponse.Holding portfolioHolding = holdingQueryService.getMyPortfolio(MEMBER_ID)
                .holdings().stream().filter(holding -> holding.playerId() == HAALAND_ID).findFirst().orElseThrow();

        assertEquals(150_000L, detail.cumulativeDividendUnit());
        assertEquals(150_000L, portfolioHolding.cumulativeDividendUnit());
        assertEquals(detail.unrealizedPnlUnit() + 150_000L, detail.totalProfitUnit());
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

        List<HoldingQueryResponse.TodayFixture> fixtures = holdingQueryService.getTodayHoldingFixtures(MEMBER_ID);

        assertEquals(1, fixtures.size());
        HoldingQueryResponse.TodayFixture fixture = fixtures.getFirst();
        assertEquals(700L, fixture.fixtureId());
        assertEquals(
                List.of(HAALAND_ID, FODEN_ID),
                fixture.players().stream()
                        .map(HoldingQueryResponse.TodayFixture.Player::playerId)
                        .sorted()
                        .toList()
        );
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
                utcTimestamp(NOW.minusSeconds(30L * 86_400L))
        );
    }

    private void insertPlayer(long playerId, String name, long listingPricePt) {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, external_player_id, name, photo_url, team, position,
                     market_value_eur_k, listing_price, total_shares,
                     es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, ?, ?, NULL, 'Manchester City', 'FW',
                        100000, ?, 10000, 10000, 4000, 'HIGH', 'LISTED', ?)
                """,
                playerId,
                10_000L + playerId,
                name,
                listingPricePt,
                utcTimestamp(NOW.minusSeconds(20L * 86_400L))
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
                utcTimestamp(NOW.minusSeconds(86_400L))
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
                utcTimestamp(kickoffAt)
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

    private Timestamp utcTimestamp(Instant instant) {
        return Timestamp.valueOf(LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
