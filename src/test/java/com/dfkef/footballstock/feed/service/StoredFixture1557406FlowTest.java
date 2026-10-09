package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 저장된 fixture 1557406의 라이브 폴링부터 FT 최종 확인까지 한 흐름으로 검증한다. */
class StoredFixture1557406FlowTest {

    private static final Path FIXTURE_DIRECTORY =
            Path.of("docs", "example_json", "Fixture", "1557406");
    private static final List<String> LIVE_FILE_NAME_LIST = List.of(
            "51분.json", "56분.json", "57분.json", "62분.json",
            "64분.json", "66분.json", "69분.json");
    private static final Instant STARTED_AT = Instant.parse("2026-08-13T12:00:00Z");
    private static final long FIXTURE_ID = 1L;
    private static final String EXTERNAL_FIXTURE_ID = "1557406";
    private static final long HOME_TEAM_ID = 47L;
    private static final long AWAY_TEAM_ID = 45L;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final FixtureListedPlayerRepository listedPlayerRepository =
            mock(FixtureListedPlayerRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PlayerMatchStatRepository playerMatchStatRepository =
            mock(PlayerMatchStatRepository.class);
    private final ApiFootballFixtureProvider fixtureProvider = mock(ApiFootballFixtureProvider.class);
    private final ApiFootballEventProvider eventProvider = mock(ApiFootballEventProvider.class);
    private final StatIngestService statIngestService = mock(StatIngestService.class);
    private final APIbasedSyncService apiBasedSyncService = mock(APIbasedSyncService.class);
    private final FeedAdminAlertService adminAlertService = mock(FeedAdminAlertService.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private final DividendService dividendService = mock(DividendService.class);
    private final FixtureRosterService rosterService = mock(FixtureRosterService.class);
    private final ApiFootballMatchStatProvider matchStatProvider = new ApiFootballMatchStatProvider();
    private final AtomicReference<FixtureSnapshot> response = new AtomicReference<>();

    private Fixture fixture;
    private BotContextFactory botContextFactory;
    private BotInputLifecycle lifecycle;
    private EventIngestService eventIngestService;

    @BeforeEach
    void setUp() {
        fixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId(EXTERNAL_FIXTURE_ID)
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(HOME_TEAM_ID)
                .homeTeam("Tottenham")
                .awayExternalTeamId(AWAY_TEAM_ID)
                .awayTeam("Everton")
                .kickoffAt(STARTED_AT.minus(Duration.ofMinutes(70)))
                .status(FixtureStatus.LIVE)
                .build();
        ReflectionTestUtils.setField(fixture, "id", FIXTURE_ID);
        fixture.snapshotOdds(2_000L, 3_500L, 4_000L, 1_000L, 1_000L,
                "API_FOOTBALL", STARTED_AT.minus(Duration.ofHours(2)));

        when(fixtureRepository.findPollingCandidates(
                eq("API_FOOTBALL"), eq(FixtureStatus.SCHEDULED), eq(FixtureStatus.LIVE), any(Instant.class)))
                .thenReturn(List.of(fixture));
        when(fixtureRepository.findWithLockById(FIXTURE_ID)).thenReturn(Optional.of(fixture));
        when(fixtureRepository.findAllById(List.of(FIXTURE_ID))).thenReturn(List.of(fixture));
        when(fixtureRepository.save(any(Fixture.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(fixtureProvider.fetchByIds(List.of(EXTERNAL_FIXTURE_ID)))
                .thenAnswer(invocation -> Map.of(EXTERNAL_FIXTURE_ID, response.get()));
        when(marketConfigService.getLong("live_polling_interval_millis")).thenReturn(300_000L);

        lifecycle = new BotInputLifecycle(mock(com.dfkef.footballstock.bot.repository.BotInputObservationRepository.class), Clock.fixed(STARTED_AT, ZoneOffset.UTC));
        botContextFactory = new BotContextFactory(
                mock(PlayerMatchEventRepository.class),
                mock(DividendPayoutRepository.class),
                mock(TradeRepository.class),
                mock(HoldingRepository.class),
                mock(WalletRepository.class),
                marketConfigService,
                new BotExpectationCalculator(),
                objectMapper,
                lifecycle,
                mock(com.dfkef.footballstock.bot.repository.BotOrderSignalRepository.class),
                mock(com.dfkef.footballstock.bot.repository.MomentumBotStateRepository.class),
                mock(com.dfkef.footballstock.bot.repository.PanicBotStateRepository.class),
                mock(com.dfkef.footballstock.bot.repository.BotInputObservationRepository.class),
                mock(com.dfkef.footballstock.market.repository.OrderRepository.class),
                mock(com.dfkef.footballstock.market.repository.PriceCandleRepository.class));
        lifecycle.initialize();

        eventIngestService = spy(new EventIngestService(
                mock(PlayerMatchEventRepository.class), fixtureRepository, playerRepository,
                rosterService, dividendService,
                org.mockito.Mockito.mock(com.dfkef.footballstock.economy.repository.DividendEntitlementRepository.class),
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class), Clock.fixed(STARTED_AT.plus(Duration.ofHours(2)), ZoneOffset.UTC)));
    }

    @Test
    @DisplayName("저장된 9개 응답을 시간순으로 폴링하고 FT 뒤 최종 스탯을 다시 확인한다")
    void processesStoredSnapshotsFromLiveRatingsThroughFinalCheck() {
        for (int index = 0; index < LIVE_FILE_NAME_LIST.size(); index++) {
            String fileName = LIVE_FILE_NAME_LIST.get(index);
            Instant polledAt = STARTED_AT.plus(Duration.ofMinutes(index));
            JsonNode root = read(fileName);
            response.set(snapshot(root, FixtureStatus.LIVE));

            pollAt(polledAt);

            String ratingSnapshotId = "API_FOOTBALL|" + EXTERNAL_FIXTURE_ID
                    + "|" + polledAt.toEpochMilli();
            var currentRatings = botContextFactory.loadTickSnapshot(List.of(), polledAt).ratingMap()
                    .entrySet().stream()
                    .filter(entry -> entry.getKey().ratingSnapshotId().equals(ratingSnapshotId))
                    .collect(java.util.stream.Collectors.toMap(
                            entry -> entry.getKey().externalPlayerId(), Map.Entry::getValue));
            Set<Long> actualPlayerIdSet = currentRatings.entrySet().stream()
                    .filter(entry -> entry.getValue().ratingMilli() != null)
                    .map(Map.Entry::getKey)
                    .collect(java.util.stream.Collectors.toSet());
            assertEquals(expectedRatedPlayerIdSet(root), actualPlayerIdSet, fileName);
            Map<Long, CoreStat> rawStats = expectedCoreStatMap(root);
            assertEquals(rawStats.keySet(), currentRatings.keySet(), fileName + " team contexts");
            rawStats.forEach((externalPlayerId, stat) -> {
                var supplied = currentRatings.get(externalPlayerId);
                Integer expectedRating = stat.minutes() == 0 && Integer.valueOf(0).equals(stat.ratingMilli())
                        ? null : stat.ratingMilli();
                assertEquals(expectedRating, supplied.ratingMilli(), fileName + " player=" + externalPlayerId);
                assertEquals(teamOf(root, externalPlayerId), supplied.externalTeamId(), fileName + " team=" + externalPlayerId);
                assertEquals(polledAt, supplied.receivedAt(), fileName + " receivedAt=" + externalPlayerId);
            });
        }

        JsonNode fullTime = read("FT.json");
        List<FixtureListedPlayer> roster = rosterFrom(fullTime);
        List<Player> playerList = playersFrom(fullTime);
        when(rosterService.findRoster(FIXTURE_ID)).thenReturn(roster);
        when(listedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(FIXTURE_ID)).thenReturn(roster);
        when(playerRepository.findAllById(roster.stream().map(FixtureListedPlayer::getPlayerId).toList()))
                .thenReturn(playerList);
        response.set(snapshot(fullTime, FixtureStatus.FINISHED));

        pollAt(STARTED_AT.plus(Duration.ofHours(2)));

        ArgumentCaptor<List<StatLine>> fullTimeStatCaptor = ArgumentCaptor.forClass(List.class);
        verify(statIngestService).ingest(eq(FIXTURE_ID), fullTimeStatCaptor.capture());
        assertEquals(40, fullTimeStatCaptor.getValue().size());
        verify(eventIngestService).onFullTime(FIXTURE_ID);
        assertEquals(FixtureStatus.FINISHED, fixture.getStatus());

        clearInvocations(statIngestService);
        JsonNode beforeDividend = read("배당 전.json");
        response.set(snapshot(beforeDividend, FixtureStatus.FINISHED));
        FixtureSettlementService settlementService = new FixtureSettlementService(
                fixtureRepository, listedPlayerRepository, playerRepository, playerMatchStatRepository,
                dividendService, marketConfigService, fixtureProvider, matchStatProvider,
                eventProvider, statIngestService, apiBasedSyncService, adminAlertService,
                executingTransactionTemplate(),
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class),
                Clock.fixed(STARTED_AT.plus(Duration.ofDays(1)), ZoneOffset.UTC));

        Set<Long> settleableFixtureIdSet = settlementService.finalCheck(List.of(FIXTURE_ID));

        ArgumentCaptor<List<StatLine>> finalStatCaptor = ArgumentCaptor.forClass(List.class);
        verify(statIngestService).ingest(eq(FIXTURE_ID), finalStatCaptor.capture());
        assertEquals(Set.of(FIXTURE_ID), settleableFixtureIdSet);
        assertEquals(expectedCoreStatMap(fullTime), coreStatMap(finalStatCaptor.getValue()));
    }

    private void pollAt(Instant polledAt) {
        LiveEventPollingScheduler scheduler = new LiveEventPollingScheduler(
                fixtureRepository, fixtureProvider, matchStatProvider, eventProvider,
                eventIngestService, statIngestService, lifecycle,
                apiBasedSyncService, adminAlertService, mock(ApplicationEventPublisher.class),
                executingTransactionTemplate(), Clock.fixed(polledAt, ZoneOffset.UTC), marketConfigService);
        scheduler.initialize();
        scheduler.pollLiveFixtures();
    }

    private FixtureSnapshot snapshot(JsonNode root, FixtureStatus status) {
        JsonNode item = root.path("response").path(0);
        return new FixtureSnapshot(
                EXTERNAL_FIXTURE_ID,
                39L, "Premier League",
                HOME_TEAM_ID, "Tottenham",
                AWAY_TEAM_ID, "Everton",
                fixture.getKickoffAt(),
                status,
                item.path("events"),
                item.path("players")
        );
    }

    private Set<Long> expectedRatedPlayerIdSet(JsonNode root) {
        return expectedCoreStatMap(root).entrySet().stream()
                .filter(entry -> entry.getValue().ratingMilli() != null)
                .filter(entry -> entry.getValue().minutes() != 0 || entry.getValue().ratingMilli() != 0)
                .map(Map.Entry::getKey)
                .collect(java.util.stream.Collectors.toSet());
    }

    private List<FixtureListedPlayer> rosterFrom(JsonNode root) {
        List<Long> externalPlayerIdList = externalPlayerIdList(root);
        return IntStream.range(0, externalPlayerIdList.size())
                .mapToObj(index -> FixtureListedPlayer.builder()
                        .fixtureId(FIXTURE_ID)
                        .playerId((long) index + 1)
                        .teamSide(sideOf(root, externalPlayerIdList.get(index)))
                        .externalTeamId(teamOf(root, externalPlayerIdList.get(index)))
                        .build())
                .toList();
    }

    private List<Player> playersFrom(JsonNode root) {
        List<Long> externalPlayerIdList = externalPlayerIdList(root);
        return IntStream.range(0, externalPlayerIdList.size())
                .mapToObj(index -> {
                    Player player = mock(Player.class);
                    when(player.getId()).thenReturn((long) index + 1);
                    when(player.getExternalPlayerId()).thenReturn(externalPlayerIdList.get(index));
                    return player;
                })
                .toList();
    }

    private List<Long> externalPlayerIdList(JsonNode root) {
        return root.path("response").path(0).path("players").valueStream()
                .flatMap(team -> team.path("players").valueStream())
                .map(player -> player.path("player").path("id").asLong())
                .toList();
    }

    private MatchSide sideOf(JsonNode root, long externalPlayerId) {
        return teamOf(root, externalPlayerId) == HOME_TEAM_ID ? MatchSide.HOME : MatchSide.AWAY;
    }

    private long teamOf(JsonNode root, long externalPlayerId) {
        return root.path("response").path(0).path("players").valueStream()
                .filter(team -> team.path("players").valueStream().anyMatch(player ->
                        player.path("player").path("id").asLong() == externalPlayerId))
                .map(team -> team.path("team").path("id").asLong())
                .findFirst()
                .orElseThrow();
    }

    private Map<Long, CoreStat> expectedCoreStatMap(JsonNode root) {
        Map<Long, CoreStat> result = new LinkedHashMap<>();
        root.path("response").path(0).path("players").valueStream()
                .flatMap(team -> team.path("players").valueStream())
                .forEach(player -> {
                    JsonNode statistics = player.path("statistics").path(0);
                    JsonNode rating = statistics.path("games").path("rating");
                    Integer ratingMilli = rating.isNull() || rating.isMissingNode()
                            || rating.asString().isBlank()
                            ? null
                            : new BigDecimal(rating.asString()).movePointRight(3).intValueExact();
                    result.put(player.path("player").path("id").asLong(), new CoreStat(
                            statistics.path("games").path("minutes").asInt(),
                            statistics.path("goals").path("total").asInt(),
                            statistics.path("goals").path("assists").asInt(),
                            ratingMilli));
                });
        return result;
    }

    private Map<Long, CoreStat> coreStatMap(List<StatLine> statLineList) {
        Map<Long, CoreStat> result = new LinkedHashMap<>();
        statLineList.forEach(statLine -> result.put(statLine.externalPlayerId(), new CoreStat(
                statLine.minutes(), statLine.goals(), statLine.assists(), statLine.ratingMilli())));
        return result;
    }

    private TransactionTemplate executingTransactionTemplate() {
        return new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
    }

    private JsonNode read(String fileName) {
        try {
            return objectMapper.readTree(Files.readString(FIXTURE_DIRECTORY.resolve(fileName)));
        } catch (IOException exception) {
            throw new IllegalStateException("stored fixture snapshot read failed: " + fileName, exception);
        }
    }

    private record CoreStat(int minutes, int goals, int assists, Integer ratingMilli) {
    }
}
