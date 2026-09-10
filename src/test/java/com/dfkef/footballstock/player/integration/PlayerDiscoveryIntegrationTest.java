package com.dfkef.footballstock.player.integration;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.data.domain.Sort.Direction.DESC;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.service.PlayerService;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        PlayerService.class,
        MarketConfigService.class,
        PlayerDiscoveryIntegrationTest.TestClockConfig.class
})
@Testcontainers
class PlayerDiscoveryIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-08-26T12:00:00Z");
    private static final long HAALAND_ID = 1L;
    private static final long FODEN_ID = 2L;
    private static final long SAKA_ID = 3L;
    private static final long YAMAL_ID = 4L;

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private PlayerService playerService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        insertMarketConfig("Premier League", "AUTUMN_SPRING");
        insertMarketConfig("K League 1", "SPRING_AUTUMN");

        insertPlayer(HAALAND_ID, "Erling Haaland", "Manchester City", "FW",
                2_000L, 10_000L, 10_000L, 4_000L);
        insertPlayer(FODEN_ID, "Phil Foden", "Manchester City", "MF",
                1_500L, 20_000L, 8_000L, 3_000L);
        insertPlayer(SAKA_ID, "Bukayo Saka", "Arsenal", "FW",
                1_800L, 10_000L, 9_000L, 3_500L);
        insertPlayer(YAMAL_ID, "Lamine Yamal", "Barcelona", "FW",
                2_200L, 10_000L, 9_500L, 3_800L);

        insertPreviousClose(HAALAND_ID, 1_000L);
        insertPreviousClose(FODEN_ID, 1_500L);
        insertPreviousClose(SAKA_ID, 2_400L);
        insertPreviousClose(YAMAL_ID, 2_000L);
    }

    @Test
    @DisplayName("리그 필터는 선수 소속값이 아니라 정산된 경기의 대회를 기준으로 적용한다")
    void filtersPlayersByPositionLeagueAndTeam() {
        insertDividendPayout(900L, HAALAND_ID, "Premier League",
                Instant.parse("2026-08-20T12:00:00Z"), 40_000L);
        insertDividendPayout(901L, SAKA_ID, "Premier League",
                Instant.parse("2026-08-21T12:00:00Z"), 35_000L);
        insertDividendPayout(902L, YAMAL_ID, "La Liga",
                Instant.parse("2026-08-22T12:00:00Z"), 38_000L);

        Page<?> result = searchPlayers(
                "FW",
                "Premier League",
                "Manchester City",
                PageRequest.of(0, 20)
        );

        assertAll(
                () -> assertEquals(1L, result.getTotalElements()),
                () -> assertEquals(List.of(HAALAND_ID), playerIds(result.getContent()))
        );
    }

    @ParameterizedTest(name = "{0} 내림차순")
    @MethodSource("supportedSorts")
    @DisplayName("가격·시가총액·등락률 정렬 기준을 적용한다")
    void sortsPlayersBySupportedMetric(String sortProperty, List<Long> expectedPlayerIds) {
        Page<?> result = searchPlayers(
                null,
                null,
                null,
                PageRequest.of(0, 20, Sort.by(DESC, sortProperty))
        );

        assertEquals(expectedPlayerIds, playerIds(result.getContent()));
    }

    @Test
    @DisplayName("정렬된 선수 목록을 요청한 페이지 크기로 나눈다")
    void pagesSortedPlayers() {
        Page<?> result = searchPlayers(
                null,
                null,
                null,
                PageRequest.of(1, 1, Sort.by(DESC, "marketCap"))
        );

        assertAll(
                () -> assertEquals(3L, result.getTotalElements()),
                () -> assertEquals(3, result.getTotalPages()),
                () -> assertEquals(List.of(HAALAND_ID), playerIds(result.getContent()))
        );
    }

    @Test
    @DisplayName("선수 상세에 전일 종가·배당 단가·ES0 기준 기대 주당 배당을 제공한다")
    void providesPreviousCloseAndDividendMetrics() {
        PlayerResponse result = playerService.getPlayer(HAALAND_ID);

        assertAll(
                () -> assertEquals(1_000L, readLong(result, "previousClosePt")),
                () -> assertEquals(4_000L, readLong(result, "dividendUnit")),
                () -> assertEquals(40_000L,
                        readLong(result, "expectedDividendPerShareUnit"))
        );
    }

    @Test
    @DisplayName("전일 일봉이 없으면 상장가를 전일 종가로 제공한다")
    void fallsBackToListingPriceWhenPreviousCloseDoesNotExist() {
        jdbcTemplate.update(
                "DELETE FROM price_candle WHERE player_id = ?",
                YAMAL_ID
        );

        PlayerResponse result = playerService.getPlayer(YAMAL_ID);

        assertEquals(2_200L, readLong(result, "previousClosePt"));
    }

    @Test
    @DisplayName("최근 10경기 배당은 시즌과 무관하게 최신 경기부터 열 건만 제공한다")
    void providesRecentTenDividendPayouts() {
        insertDividendHistory();

        Page<?> result = getPlayerDividends(
                HAALAND_ID,
                "RECENT_10",
                PageRequest.of(0, 10, Sort.by(DESC, "kickoffAt"))
        );

        assertEquals(
                List.of(111L, 110L, 109L, 108L, 107L, 106L, 105L, 104L, 103L, 102L),
                fixtureIds(result.getContent())
        );
    }

    @Test
    @DisplayName("이번 시즌 배당은 MarketConfig의 리그별 시즌제로 경기 범위를 계산한다")
    void providesCurrentSeasonDividendPayoutsUsingCompetitionSeasonCycle() {
        insertDividendPayout(700L, HAALAND_ID, "Premier League",
                Instant.parse("2026-06-30T12:00:00Z"), 30_000L);
        insertDividendPayout(701L, HAALAND_ID, "Premier League",
                Instant.parse("2026-07-01T12:00:00Z"), 31_000L);
        insertDividendPayout(702L, HAALAND_ID, "K League 1",
                Instant.parse("2025-12-31T12:00:00Z"), 32_000L);
        insertDividendPayout(703L, HAALAND_ID, "K League 1",
                Instant.parse("2026-01-01T12:00:00Z"), 33_000L);

        Page<?> result = getPlayerDividends(
                HAALAND_ID,
                "CURRENT_SEASON",
                PageRequest.of(0, 20, Sort.by(DESC, "kickoffAt"))
        );

        assertEquals(
                List.of(701L, 703L),
                fixtureIds(result.getContent())
        );
    }

    @Test
    @DisplayName("전체 배당은 모든 시즌의 경기별 배당을 최신순으로 제공한다")
    void providesAllDividendPayouts() {
        insertDividendHistory();

        Page<?> result = getPlayerDividends(
                HAALAND_ID,
                "ALL",
                PageRequest.of(0, 100, Sort.by(DESC, "kickoffAt"))
        );

        assertAll(
                () -> assertEquals(
                        List.of(111L, 110L, 109L, 108L, 107L, 106L,
                                105L, 104L, 103L, 102L, 101L, 100L),
                        fixtureIds(result.getContent())
                ),
                () -> assertEquals(40_011L,
                        readLong(result.getContent().getFirst(), "perShareAmountUnit"))
        );
    }

    private static Stream<Arguments> supportedSorts() {
        return Stream.of(
                Arguments.of("price", List.of(YAMAL_ID, HAALAND_ID, SAKA_ID, FODEN_ID)),
                Arguments.of("marketCap", List.of(FODEN_ID, YAMAL_ID, HAALAND_ID, SAKA_ID)),
                Arguments.of("changeRate", List.of(HAALAND_ID, YAMAL_ID, FODEN_ID, SAKA_ID))
        );
    }

    private Page<?> searchPlayers(
            String position,
            String competition,
            String team,
            Pageable pageable
    ) {
        try {
            Method method = PlayerService.class.getMethod(
                    "getPlayers",
                    String.class,
                    String.class,
                    String.class,
                    Pageable.class
            );
            return (Page<?>) method.invoke(
                    playerService,
                    position,
                    competition,
                    team,
                    pageable
            );
        } catch (ReflectiveOperationException exception) {
            throw contractFailure("PlayerService.getPlayers 필터·페이지 계약이 필요합니다", exception);
        }
    }

    private Page<?> getPlayerDividends(
            long playerId,
            String rangeName,
            Pageable pageable
    ) {
        Method method = Arrays.stream(PlayerService.class.getMethods())
                .filter(candidate -> candidate.getName().equals("getPlayerDividends"))
                .filter(candidate -> candidate.getParameterCount() == 3)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "PlayerService.getPlayerDividends(playerId, range, pageable) 계약이 필요합니다"
                ));

        try {
            Class<? extends Enum> rangeType = method.getParameterTypes()[1]
                    .asSubclass(Enum.class);
            Enum<?> range = Enum.valueOf(rangeType, rangeName);
            return (Page<?>) method.invoke(
                    playerService,
                    playerId,
                    range,
                    pageable
            );
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            throw contractFailure("선수 경기별 배당 조회 계약을 호출할 수 없습니다", exception);
        }
    }

    private List<Long> playerIds(List<?> players) {
        return players.stream()
                .map(player -> readLong(player, "id"))
                .toList();
    }

    private List<Long> fixtureIds(List<?> payouts) {
        return payouts.stream()
                .map(payout -> readLong(payout, "fixtureId"))
                .toList();
    }

    private long readLong(Object target, String property) {
        Object value = readProperty(target, property);
        assertNotNull(value, property + " 값이 필요합니다");
        return ((Number) value).longValue();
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
                throw contractFailure(property + " 응답 필드가 필요합니다", exception);
            }
        } catch (ReflectiveOperationException exception) {
            throw contractFailure(property + " 응답 필드를 읽을 수 없습니다", exception);
        }
    }

    private AssertionError contractFailure(String message, Exception exception) {
        Throwable cause = exception instanceof InvocationTargetException
                ? ((InvocationTargetException) exception).getTargetException()
                : exception;
        return new AssertionError(message, cause);
    }

    private void insertPlayer(
            long playerId,
            String name,
            String team,
            String position,
            long listingPrice,
            long totalShares,
            long es0BaselineMilli,
            long dividendUnit
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, external_player_id, name, photo_url, team, position,
                     market_value_eur_m, listing_price, total_shares,
                     es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, ?, ?, NULL, ?, ?, 100, ?, ?, ?, ?, 'MEDIUM', 'LISTED', ?)
                """,
                playerId,
                10_000L + playerId,
                name,
                team,
                position,
                listingPrice,
                totalShares,
                es0BaselineMilli,
                dividendUnit,
                Timestamp.from(NOW.minusSeconds(86_400L))
        );
    }

    private void insertMarketConfig(String key, String value) {
        jdbcTemplate.update(
                "INSERT INTO market_config (config_key, config_value) VALUES (?, ?)",
                key,
                value
        );
    }

    private void insertPreviousClose(long playerId, long closePrice) {
        jdbcTemplate.update(
                """
                INSERT INTO price_candle
                    (player_id, candle_interval, bucket_start,
                     open_price, high_price, low_price, close_price, volume)
                VALUES (?, 'DAY_1', ?, ?, ?, ?, ?, 100)
                """,
                playerId,
                Timestamp.from(Instant.parse("2026-08-25T00:00:00Z")),
                closePrice,
                closePrice,
                closePrice,
                closePrice
        );
    }

    private void insertDividendHistory() {
        IntStream.range(0, 12).forEach(index -> {
            long fixtureId = 100L + index;
            Instant kickoffAt = Instant.parse("2025-06-01T12:00:00Z")
                    .plusSeconds(index * 30L * 86_400L);

            insertDividendPayout(
                    fixtureId,
                    HAALAND_ID,
                    "Premier League",
                    kickoffAt,
                    40_000L + index
            );
        });
    }

    private void insertDividendPayout(
            long fixtureId,
            long playerId,
            String competition,
            Instant kickoffAt,
            long perShareAmount
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO fixture
                    (id, provider, external_fixture_id, competition,
                     home_team, away_team, kickoff_at, status, finished_at)
                VALUES (?, 'API_FOOTBALL', ?, ?,
                        'Manchester City', 'Arsenal', ?, 'FINISHED', ?)
                """,
                fixtureId,
                "fixture-" + fixtureId,
                competition,
                Timestamp.from(kickoffAt),
                Timestamp.from(kickoffAt.plusSeconds(7_200L))
        );
        jdbcTemplate.update(
                """
                INSERT INTO dividend_payout
                    (fixture_id, player_id, stat_score_milli,
                     per_share_amount, settled_at)
                VALUES (?, ?, 10000, ?, ?)
                """,
                fixtureId,
                playerId,
                perShareAmount,
                Timestamp.from(kickoffAt.plusSeconds(10_800L))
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
