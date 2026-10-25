package com.dfkef.footballstock.player.integration;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.springframework.data.domain.Sort.Direction.DESC;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.player.dto.PlayerDividendResponse;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.service.PlayerService;
import jakarta.persistence.EntityManager;
import java.lang.reflect.InvocationTargetException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@ActiveProfiles("test")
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

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private DividendPayoutRepository dividendPayoutRepository;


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
    void latestTradeIdPerPlayerDrivesListDetailAndPriceAndMarketCapSorts() {
        jdbcTemplate.update("""
                INSERT INTO member (id, email, password_hash, nickname, role, created_at)
                VALUES (10, 'buyer@example.com', 'password', 'Buyer', 'USER', ?),
                       (20, 'seller@example.com', 'password', 'Seller', 'USER', ?)
                """, Timestamp.from(NOW), Timestamp.from(NOW));
        // 최신 ID의 가격은 상장가·최고 체결가와 다르고, 체결 시각의 최대값도 사용하지 않는다.
        insertTrade(10L, HAALAND_ID, 9_000L, NOW.minusSeconds(60));
        insertTrade(20L, HAALAND_ID, 3_100L, NOW.minusSeconds(120));
        insertTrade(30L, FODEN_ID, 8_000L, NOW.minusSeconds(60));
        insertTrade(40L, FODEN_ID, 2_500L, NOW.minusSeconds(120));
        insertTrade(1_000L, YAMAL_ID, 4_100L, NOW.minusSeconds(30));
        // Saka는 무체결이므로 기존 상장가 1,800pt를 사용한다.
        Map<Long, Long> expectedPrices = Map.of(
                HAALAND_ID, 3_100L, FODEN_ID, 2_500L, SAKA_ID, 1_800L, YAMAL_ID, 4_100L);
        Map<Long, Long> expectedMarketCaps = Map.of(
                HAALAND_ID, 31_000L, FODEN_ID, 50_000L, SAKA_ID, 18_000L, YAMAL_ID, 41_000L);

        var players = playerService.getPlayers(null, null, null, null, PageRequest.of(0, 20));
        assertEquals(4L, players.getTotalElements());
        assertEquals(List.of(HAALAND_ID, FODEN_ID, SAKA_ID, YAMAL_ID), playerIds(players.getContent()));
        for (PlayerResponse player : players.getContent()) {
            assertEquals(expectedPrices.get(player.id()).longValue(), player.lastPricePt());
            assertEquals(expectedMarketCaps.get(player.id()).longValue(), player.marketCapEurK());
            assertEquals(player, playerService.getPlayer(player.id()));
        }

        assertEquals(List.of(YAMAL_ID, HAALAND_ID, FODEN_ID, SAKA_ID), playerIds(
                playerService.getPlayers(null, null, null, null,
                        PageRequest.of(0, 20, Sort.by(DESC, "price"))).getContent()));
        assertEquals(List.of(SAKA_ID, FODEN_ID, HAALAND_ID, YAMAL_ID), playerIds(
                playerService.getPlayers(null, null, null, null,
                        PageRequest.of(0, 20, Sort.by("price"))).getContent()));
        assertEquals(List.of(FODEN_ID, YAMAL_ID, HAALAND_ID, SAKA_ID), playerIds(
                playerService.getPlayers(null, null, null, null,
                        PageRequest.of(0, 20, Sort.by(DESC, "marketCap"))).getContent()));
        assertEquals(List.of(SAKA_ID, HAALAND_ID, YAMAL_ID, FODEN_ID), playerIds(
                playerService.getPlayers(null, null, null, null,
                        PageRequest.of(0, 20, Sort.by("marketCap"))).getContent()));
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
                () -> assertEquals(4L, result.getTotalElements()),
                () -> assertEquals(4, result.getTotalPages()),
                () -> assertEquals(List.of(YAMAL_ID), playerIds(result.getContent()))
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
        jdbcTemplate.update("""
                INSERT INTO player_match_stat
                    (fixture_id, player_id, minutes, goals, assists, rating_milli, red_cards, team_side)
                VALUES (111, ?, 90, 1, 0, 7700, 0, 'HOME'),
                       (110, ?, 12, 0, 0, 0, 0, 'HOME')
                """, HAALAND_ID, HAALAND_ID);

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
                        readLong(result.getContent().getFirst(), "perShareAmountUnit")),
                () -> assertEquals(7_700L, readLong(result.getContent().getFirst(), "ratingMilli")),
                () -> assertEquals(0L, readLong(result.getContent().get(1), "ratingMilli")),
                () -> assertNull(readProperty(result.getContent().get(2), "ratingMilli"))
        );
    }

    @Test
    @DisplayName("실제 MySQL 스키마는 임시 배당의 미정산 시각을 NULL로 저장할 수 있다")
    void provisionalDividendSettledAtColumnIsNullable() {
        String nullable = jdbcTemplate.queryForObject("""
                SELECT IS_NULLABLE
                FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA = DATABASE()
                  AND TABLE_NAME = 'dividend_payout'
                  AND COLUMN_NAME = 'settled_at'
                """, String.class);

        assertEquals("YES", nullable,
                "임시 배당 조회 검증 전에 dividend_payout.settled_at의 NULL 저장이 가능해야 합니다");
    }

    @ParameterizedTest(name = "{0}: 미정산 시각과 0원, 스탯 결측·실제 0")
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLEMENT_CANCELED", "SETTLED"})
    @DisplayName("유저 배당 이력은 임시·보류·취소와 확정 0원을 상태 및 스탯과 함께 제공한다")
    void providesProvisionalAndCompletedZeroDividendHistory(FixtureStatus fixtureStatus) {
        // 같은 킥오프의 두 행으로 경기 ID 정렬과 스탯 결측·실제 0을 함께 확인한다.
        Instant kickoffAt = NOW.minusSeconds(2L * 86_400L);
        Instant settledAt = fixtureStatus == FixtureStatus.SETTLED ? NOW.minusSeconds(60) : null;
        long score = settledAt == null ? 10_000L : 0L;
        long amount = settledAt == null ? 40_000L : 0L;
        insertDividendPayout(500L, HAALAND_ID, "Premier League", kickoffAt,
                fixtureStatus, score, amount, settledAt);
        insertDividendPayout(501L, HAALAND_ID, "Premier League", kickoffAt,
                fixtureStatus, score, amount, settledAt);
        insertMatchStat(501L, HAALAND_ID, "HOME", 12, 0);

        // 실제 native projection과 API DTO 모두 동일한 경기 상태를 제공한다.
        var history = dividendPayoutRepository.findPlayerDividendHistory(HAALAND_ID);
        Page<PlayerDividendResponse> result = playerService.getPlayerDividends(
                HAALAND_ID, PlayerService.DividendRange.ALL, PageRequest.of(0, 20));
        assertEquals(List.of(501L, 500L), history.stream()
                .map(DividendPayoutRepository.PlayerDividendHistory::getFixtureId).toList());
        assertEquals(List.of(501L, 500L), result.getContent().stream()
                .map(PlayerDividendResponse::fixtureId).toList());
        for (var row : history) {
            assertEquals(fixtureStatus.name(), row.getFixtureStatus());
            assertEquals(settledAt, row.getSettledAt());
        }
        for (PlayerDividendResponse response : result) {
            assertEquals(fixtureStatus, response.fixtureStatus());
            assertEquals(settledAt, response.settledAt());
            assertEquals(score, response.statScoreMilli());
            assertEquals(amount, response.perShareAmountUnit());
        }
        PlayerDividendResponse actualZero = result.getContent().getFirst();
        PlayerDividendResponse missingStat = result.getContent().get(1);
        assertAll(
                () -> assertEquals(Integer.valueOf(12), actualZero.minutes()),
                () -> assertEquals(Integer.valueOf(0), actualZero.ratingMilli()),
                () -> assertEquals(Integer.valueOf(0), actualZero.goals()),
                () -> assertEquals(Integer.valueOf(0), actualZero.assists()),
                () -> assertEquals(Integer.valueOf(0), actualZero.redCards()),
                () -> assertNull(missingStat.minutes()),
                () -> assertNull(missingStat.ratingMilli()),
                () -> assertNull(missingStat.goals()),
                () -> assertNull(missingStat.assists()),
                () -> assertNull(missingStat.redCards())
        );
    }

    @ParameterizedTest
    @EnumSource(PlayerService.DividendRange.class)
    @DisplayName("임시 배당이 추가되어도 최근 10경기·이번 시즌·전체의 최신순 범위를 유지한다")
    void preservesDividendRangesWithProvisionalRows(PlayerService.DividendRange range) {
        insertDividendHistory();
        List<FixtureStatus> statuses = List.of(FixtureStatus.FINISHED,
                FixtureStatus.SETTLEMENT_HELD, FixtureStatus.SETTLEMENT_CANCELED, FixtureStatus.SETTLED);
        for (int index = 0; index < statuses.size(); index++) {
            FixtureStatus status = statuses.get(index);
            insertDividendPayout(500L + index, HAALAND_ID, "Premier League",
                    Instant.parse("2026-08-20T12:00:00Z").plusSeconds(index * 86_400L),
                    status, 0L, 0L, status == FixtureStatus.SETTLED ? NOW.minusSeconds(60) : null);
        }
        List<Long> expected = switch (range) {
            case RECENT_10 -> List.of(503L, 502L, 501L, 500L, 111L, 110L, 109L, 108L, 107L, 106L);
            case CURRENT_SEASON -> List.of(503L, 502L, 501L, 500L);
            case ALL -> List.of(503L, 502L, 501L, 500L, 111L, 110L, 109L, 108L,
                    107L, 106L, 105L, 104L, 103L, 102L, 101L, 100L);
        };

        Page<PlayerDividendResponse> result = playerService.getPlayerDividends(
                HAALAND_ID, range, PageRequest.of(0, 100));

        assertEquals(expected.size(), result.getTotalElements());
        assertEquals(expected, result.getContent().stream().map(PlayerDividendResponse::fixtureId).toList());
        Page<PlayerDividendResponse> nextPage = playerService.getPlayerDividends(
                HAALAND_ID, range, PageRequest.of(1, 2));
        assertEquals(expected.size(), nextPage.getTotalElements());
        assertEquals(expected.subList(2, 4), nextPage.getContent().stream()
                .map(PlayerDividendResponse::fixtureId).toList());
    }

    @ParameterizedTest
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLEMENT_CANCELED", "SETTLED"})
    @DisplayName("대회 필터에는 확정 0원만 포함하고 임시·보류·취소 배당은 제외한다")
    void discoveryRequiresCompletedDividendInRequestedCompetition(FixtureStatus status) {
        insertDividendPayout(500L, HAALAND_ID, "Premier League", NOW.minusSeconds(172_800),
                status, 0L, 0L, status == FixtureStatus.SETTLED ? NOW.minusSeconds(60) : null);
        insertDividendPayout(501L, FODEN_ID, "Premier League", NOW.minusSeconds(172_800),
                FixtureStatus.SETTLED, 0L, 0L, NOW.minusSeconds(60));

        var result = playerService.getPlayers(null, null, "Premier League", null, PageRequest.of(0, 20));

        List<Long> expected = status == FixtureStatus.SETTLED
                ? List.of(HAALAND_ID, FODEN_ID) : List.of(FODEN_ID);
        assertEquals(expected.size(), result.getTotalElements());
        assertEquals(expected, result.getContent().stream().map(PlayerResponse::id).toList());
    }

    @ParameterizedTest
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLEMENT_CANCELED"})
    @DisplayName("다른 대회의 확정 배당으로 요청 대회의 미정산 배당을 통과시키지 않는다")
    void completedOtherCompetitionDoesNotQualifyProvisionalCompetition(FixtureStatus status) {
        insertDividendPayout(500L, HAALAND_ID, "La Liga", NOW.minusSeconds(259_200),
                FixtureStatus.SETTLED, 0L, 0L, NOW.minusSeconds(86_400));
        insertDividendPayout(501L, HAALAND_ID, "Premier League", NOW.minusSeconds(172_800),
                status, 10_000L, 40_000L, null);

        var targetCompetition = playerService.getPlayers(
                "Haaland", null, "Premier League", null, PageRequest.of(0, 20));
        var completedCompetition = playerService.getPlayers(
                "Haaland", null, "La Liga", null, PageRequest.of(0, 20));

        assertEquals(0L, targetCompetition.getTotalElements());
        assertEquals(List.of(), targetCompetition.getContent());
        assertEquals(List.of(HAALAND_ID), completedCompetition.getContent().stream().map(PlayerResponse::id).toList());
    }

    @ParameterizedTest(name = "{0}, settledAt={1}, side={2}")
    @MethodSource("settledExpectationCases")
    @DisplayName("봇 정산 기대치 이력은 틱 시각까지 확정된 0원을 포함하고 미정산·미래 확정을 제외한다")
    void settledExpectationHistoryUsesCompletedTimestampOnly(
            FixtureStatus status, Instant settledAt, String side, boolean included) {
        // FK가 유효한 스탯과 홈·원정 난이도를 모두 준비해 지급 시각 필터만 검증한다.
        insertDividendPayout(500L, HAALAND_ID, "Premier League", NOW.minusSeconds(172_800),
                status, 0L, 0L, settledAt);
        jdbcTemplate.update("""
                UPDATE fixture SET home_difficulty_weight_milli = 700,
                    away_difficulty_weight_milli = 1300 WHERE id = 500
                """);
        insertMatchStat(500L, HAALAND_ID, side, 90, 0);

        var history = dividendPayoutRepository.findSettledExpectationHistoryByPlayerIdIn(List.of(HAALAND_ID), NOW);

        assertEquals(included ? 1 : 0, history.size());
        if (included) {
            assertEquals(Long.valueOf(HAALAND_ID), history.getFirst().getPlayerId());
            assertEquals(Long.valueOf(0), history.getFirst().getStatScoreMilli());
            assertEquals(Long.valueOf(side.equals("HOME") ? 700 : 1300), history.getFirst().getDifficultyWeightMilli());
        }
    }

    @Test
    @DisplayName("봇 정산 이력은 지급 시각과 무관하게 선수·킥오프·배당 ID 순서를 유지한다")
    void settledExpectationHistoryKeepsPlayerKickoffAndPayoutIdOrder() {
        Instant olderKickoff = NOW.minusSeconds(4L * 86_400L);
        Instant newerKickoff = NOW.minusSeconds(3L * 86_400L);
        insertDividendPayout(500L, HAALAND_ID, "Premier League", newerKickoff,
                FixtureStatus.SETTLED, 0L, 0L, NOW.minusSeconds(60));
        insertDividendPayout(501L, HAALAND_ID, "Premier League", olderKickoff,
                FixtureStatus.SETTLED, 1_000L, 4_000L, NOW);
        insertDividendPayout(502L, HAALAND_ID, "Premier League", newerKickoff,
                FixtureStatus.SETTLED, 2_000L, 8_000L, NOW.minusSeconds(120));
        insertDividendPayout(503L, FODEN_ID, "Premier League", olderKickoff.minusSeconds(86_400),
                FixtureStatus.SETTLED, 3_000L, 9_000L, NOW.minusSeconds(180));
        for (long fixtureId : List.of(500L, 501L, 502L, 503L)) {
            jdbcTemplate.update("""
                    UPDATE fixture SET home_difficulty_weight_milli = 700,
                        away_difficulty_weight_milli = 1300 WHERE id = ?
                    """, fixtureId);
            insertMatchStat(fixtureId, fixtureId == 503L ? FODEN_ID : HAALAND_ID,
                    fixtureId == 501L ? "AWAY" : "HOME", 90, 0);
        }
        List<Long> expectedPayoutIds = List.of(501L, 500L, 502L, 503L).stream()
                .map(fixtureId -> jdbcTemplate.queryForObject(
                        "SELECT id FROM dividend_payout WHERE fixture_id = ?", Long.class, fixtureId)).toList();

        var history = dividendPayoutRepository.findSettledExpectationHistoryByPlayerIdIn(
                List.of(FODEN_ID, HAALAND_ID), NOW);

        assertEquals(expectedPayoutIds, history.stream()
                .map(DividendPayoutRepository.SettledExpectationHistory::getPayoutId).toList());
        assertEquals(List.of(1_000L, 0L, 2_000L, 3_000L), history.stream()
                .map(DividendPayoutRepository.SettledExpectationHistory::getStatScoreMilli).toList());
        assertEquals(List.of(1_300L, 700L, 700L, 700L), history.stream()
                .map(DividendPayoutRepository.SettledExpectationHistory::getDifficultyWeightMilli).toList());
    }

    private static Stream<Arguments> settledExpectationCases() {
        return Stream.of(
                Arguments.of(FixtureStatus.FINISHED, null, "HOME", false),
                Arguments.of(FixtureStatus.SETTLEMENT_HELD, null, "AWAY", false),
                Arguments.of(FixtureStatus.SETTLEMENT_CANCELED, null, "HOME", false),
                Arguments.of(FixtureStatus.SETTLED, NOW.minusSeconds(1), "HOME", true),
                Arguments.of(FixtureStatus.SETTLED, NOW, "AWAY", true),
                Arguments.of(FixtureStatus.SETTLED, NOW.plusSeconds(1), "AWAY", false)
        );
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"haal", "  HAALAND  "})
    void nameSearchIgnoresCaseAndTrimsWhitespace(String query) {
        var page = playerService.getPlayers(query, null, null, null, PageRequest.of(0, 20));
        assertEquals(List.of(HAALAND_ID), playerIds(page.getContent()));
    }

    @Test
    void sortsAscendingAndUsesIdToBreakPriceTies() {
        var ascending = searchPlayers(null, null, null, PageRequest.of(0, 20, Sort.by("price")));
        assertEquals(List.of(FODEN_ID, SAKA_ID, HAALAND_ID, YAMAL_ID), playerIds(ascending.getContent()));
        jdbcTemplate.update("UPDATE player SET listing_price = 2000");
        entityManager.clear();
        var tied = searchPlayers(null, null, null, PageRequest.of(0, 20, Sort.by(DESC, "price")));
        assertEquals(List.of(HAALAND_ID, FODEN_ID, SAKA_ID, YAMAL_ID), playerIds(tied.getContent()));
    }

    @Test
    void emptyFiltersAndOutOfRangePagesKeepAccurateTotals() {
        var all = playerService.getPlayers(" ", "", " ", "", PageRequest.of(9, 2));
        assertEquals(4L, all.getTotalElements());
        assertEquals(2, all.getTotalPages());
        assertEquals(List.of(), all.getContent());
        var empty = playerService.getPlayers("unknown", null, null, null, PageRequest.of(0, 2));
        assertEquals(0L, empty.getTotalElements());
        assertEquals(List.of(), empty.getContent());
    }

    @Test
    void currentLeagueQueryDeduplicatesAndOrdersLinkedListedAndSuspendedPlayers() {
        for (long id : List.of(39L, 78L, 140L, 2L)) {
            jdbcTemplate.update("INSERT INTO competition (api_football_league_id, country_name, name, listing_supported, fixture_supported) VALUES (?, 'Country', ?, TRUE, TRUE)",
                    id, id == 39L ? "Premier League" : "La Liga");
        }
        jdbcTemplate.update("INSERT INTO team (api_football_team_id, name, national, current_league_id) VALUES (50, 'City', FALSE, 39), (60, 'Arsenal', FALSE, 140), (70, 'Barcelona', FALSE, 78)");
        jdbcTemplate.update("UPDATE player SET external_team_id = 50 WHERE id IN (?, ?)", HAALAND_ID, FODEN_ID);
        jdbcTemplate.update("UPDATE player SET external_team_id = 60, status = 'SUSPENDED' WHERE id = ?", SAKA_ID);
        jdbcTemplate.update("UPDATE player SET external_team_id = 70 WHERE id = ?", YAMAL_ID);
        var leagues = playerService.getLeagues();
        assertEquals(List.of(78L, 140L, 39L), leagues.stream().map(PlayerResponse.League::leagueId).toList());
        assertEquals(List.of("La Liga", "La Liga", "Premier League"), leagues.stream().map(PlayerResponse.League::leagueName).toList());
    }

    private static Stream<Arguments> supportedSorts() {
        return Stream.of(
                Arguments.of("price", List.of(YAMAL_ID, HAALAND_ID, SAKA_ID, FODEN_ID)),
                Arguments.of("marketCap", List.of(FODEN_ID, YAMAL_ID, HAALAND_ID, SAKA_ID)),
                Arguments.of("changeRate", List.of(HAALAND_ID, YAMAL_ID, FODEN_ID, SAKA_ID))
        );
    }

    private Page<?> searchPlayers(String position, String competition, String team, Pageable pageable) {
        return playerService.getPlayers(null, position, competition, team, pageable);
    }

    private Page<?> getPlayerDividends(long playerId, String rangeName, Pageable pageable) {
        return playerService.getPlayerDividends(playerId, PlayerService.DividendRange.valueOf(rangeName), pageable);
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
                     market_value_eur_k, listing_price, total_shares,
                     es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, ?, ?, NULL, ?, ?, 100000, ?, ?, ?, ?, 'HIGH', 'LISTED', ?)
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

    private void insertTrade(long tradeId, long playerId, long price, Instant executedAt) {
        long buyOrderId = tradeId * 2L;
        long sellOrderId = buyOrderId + 1L;
        Timestamp timestamp = Timestamp.from(executedAt);
        jdbcTemplate.update("""
                INSERT INTO orders
                    (id, member_id, player_id, side, price, quantity, remaining_quantity,
                     status, fee_rate_snapshot_bp, created_at, updated_at)
                VALUES (?, 10, ?, 'BUY', ?, 1, 0, 'FILLED', 25, ?, ?),
                       (?, 20, ?, 'SELL', ?, 1, 0, 'FILLED', 25, ?, ?)
                """, buyOrderId, playerId, price, timestamp, timestamp,
                sellOrderId, playerId, price, timestamp, timestamp);
        jdbcTemplate.update("""
                INSERT INTO trade
                    (id, player_id, buy_order_id, sell_order_id, price, quantity,
                     buyer_id, seller_id, seller_cost_basis_unit, executed_at)
                VALUES (?, ?, ?, ?, ?, 1, 10, 20, 0, ?)
                """, tradeId, playerId, buyOrderId, sellOrderId, price, timestamp);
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
        insertDividendPayout(fixtureId, playerId, competition, kickoffAt,
                FixtureStatus.FINISHED, 10_000L, perShareAmount, kickoffAt.plusSeconds(10_800L));
    }

    private void insertDividendPayout(
            long fixtureId, long playerId, String competition, Instant kickoffAt,
            FixtureStatus fixtureStatus, long statScoreMilli, long perShareAmount, Instant settledAt
    ) {
        // MySQL DATETIME에는 UTC 시각 값을 넣어 Hibernate의 Instant 조회 조건과 맞춘다.
        jdbcTemplate.update(
                """
                INSERT INTO fixture
                    (id, provider, external_fixture_id, competition,
                     home_team, away_team, kickoff_at, status, finished_at)
                VALUES (?, 'API_FOOTBALL', ?, ?,
                        'Manchester City', 'Arsenal', ?, ?, ?)
                """,
                fixtureId,
                "fixture-" + fixtureId,
                competition,
                LocalDateTime.ofInstant(kickoffAt, ZoneOffset.UTC),
                fixtureStatus.name(),
                LocalDateTime.ofInstant(kickoffAt.plusSeconds(7_200L), ZoneOffset.UTC)
        );
        jdbcTemplate.update(
                """
                INSERT INTO dividend_payout
                    (fixture_id, player_id, stat_score_milli,
                     per_share_amount, settled_at)
                VALUES (?, ?, ?, ?, ?)
                """,
                fixtureId,
                playerId,
                statScoreMilli,
                perShareAmount,
                settledAt == null ? null : LocalDateTime.ofInstant(settledAt, ZoneOffset.UTC)
        );
    }

    private void insertMatchStat(long fixtureId, long playerId, String side, int minutes, int ratingMilli) {
        jdbcTemplate.update("""
                INSERT INTO player_match_stat
                    (fixture_id, player_id, minutes, goals, assists, rating_milli, red_cards, team_side)
                VALUES (?, ?, ?, 0, 0, ?, 0, ?)
                """, fixtureId, playerId, minutes, ratingMilli, side);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
