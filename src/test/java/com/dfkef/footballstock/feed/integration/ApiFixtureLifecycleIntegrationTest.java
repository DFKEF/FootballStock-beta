package com.dfkef.footballstock.feed.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest.PlayerSelection;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.FixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.feed.service.APIbasedSyncService;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FeedAdminAlertService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.feed.service.FixtureSaveService;
import com.dfkef.footballstock.feed.service.FixtureSettlementService;
import com.dfkef.footballstock.feed.service.LiveEventPollingScheduler;
import com.dfkef.footballstock.feed.service.StatIngestService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** M8b — 관리자 API 경기 등록부터 라이브·종료·최종 확인까지의 저장소 연결 검증. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class ApiFixtureLifecycleIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");
    private static final long EXTERNAL_PLAYER_ID = 276L;

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4"))
            .withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private FixtureRepository fixtureRepository;

    @Autowired
    private FixtureListedPlayerRepository listedPlayerRepository;

    @Autowired
    private PlayerMatchEventRepository eventRepository;

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private PlayerMatchStatRepository matchStatRepository;

    @Autowired
    private CompetitionClassificationRepository competitionClassificationRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private ApiFootballFixtureProvider fixtureProvider;
    private ApiFootballMatchStatProvider matchStatProvider;
    private FixtureOddsProvider oddsProvider;
    private DividendService dividendService;
    private BotContextFactory botContextFactory;
    private ApplicationEventPublisher eventPublisher;
    private FixtureRosterService rosterService;
    private FixtureSaveService fixtureSaveService;
    private StatIngestService statIngestService;
    private ApiFootballEventProvider eventProvider;
    private APIbasedSyncService syncService;
    private LiveEventPollingScheduler pollingScheduler;

    @BeforeEach
    void setUp() {
        fixtureProvider = mock(ApiFootballFixtureProvider.class);
        matchStatProvider = mock(ApiFootballMatchStatProvider.class);
        oddsProvider = mock(FixtureOddsProvider.class);
        dividendService = mock(DividendService.class);
        botContextFactory = mock(BotContextFactory.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        FeedAdminAlertService adminAlertService = mock(FeedAdminAlertService.class);
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);

        rosterService = new FixtureRosterService(
                listedPlayerRepository, fixtureRepository, playerRepository);
        fixtureSaveService = new FixtureSaveService(
                fixtureRepository, new FixtureWeightCalculator(), clock);
        statIngestService = new StatIngestService(
                matchStatRepository, playerRepository, rosterService);
        EventIngestService eventIngestService = new EventIngestService(
                eventRepository, fixtureRepository, playerRepository,
                rosterService, dividendService, clock);
        eventProvider = new ApiFootballEventProvider(eventRepository, eventIngestService);
        syncService = new APIbasedSyncService(
                fixtureRepository,
                fixtureSaveService,
                playerRepository,
                competitionClassificationRepository,
                rosterService,
                fixtureProvider,
                List.of(oddsProvider),
                adminAlertService,
                eventPublisher,
                transactionTemplate,
                clock);
        // 관리자 설정 주기 5분을 킥오프 전 대기 구간으로도 쓰게 한다.
        MarketConfigService marketConfigService = mock(MarketConfigService.class);
        when(marketConfigService.getLong("live_polling_interval_millis")).thenReturn(300_000L);
        pollingScheduler = new LiveEventPollingScheduler(
                fixtureRepository,
                fixtureProvider,
                matchStatProvider,
                eventProvider,
                eventIngestService,
                statIngestService,
                botContextFactory,
                syncService,
                adminAlertService,
                eventPublisher,
                transactionTemplate,
                clock,
                marketConfigService);
        pollingScheduler.initialize();
    }

    @Test
    @DisplayName("관리자 명단 교체 뒤 자동 동기화와 경기 전 재확인이 돌아도 경기와 선택 명단을 유지한다")
    void manualRosterSurvivesRepeatedRegistrationSyncAndPreflight() {
        Player keptPlayer = savePlayer(EXTERNAL_PLAYER_ID, 50L, "Kept");
        Player excludedPlayer = savePlayer(307L, 42L, "Excluded");
        String externalFixtureId = "m8b-1";
        stubRegistrationSnapshot(externalFixtureId, FixtureStatus.SCHEDULED, NOW.plusSeconds(3_600));

        long fixtureId = syncService.registerFixture(request(
                externalFixtureId,
                new PlayerSelection(EXTERNAL_PLAYER_ID, MatchSide.HOME),
                new PlayerSelection(307L, MatchSide.AWAY)));
        syncService.registerFixture(request(
                externalFixtureId,
                new PlayerSelection(EXTERNAL_PLAYER_ID, MatchSide.HOME)));

        when(fixtureProvider.fetchCandidateTeams(EXTERNAL_PLAYER_ID)).thenReturn(List.of());
        when(oddsProvider.fetchPreKickoff(any(Fixture.class)))
                .thenReturn(Optional.of(new OddsQuote(2_000L, 3_500L, 4_000L)));
        when(oddsProvider.providerKey()).thenReturn("API_FOOTBALL");
        syncService.syncUpcoming();
        syncService.recheckFixture(fixtureId);

        Fixture fixture = fixtureRepository.findById(fixtureId).orElseThrow();
        List<FixtureListedPlayer> roster =
                listedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(fixtureId);
        assertTrue(fixture.isManualRosterConfirmed());
        assertEquals(FixtureStatus.SCHEDULED, fixture.getStatus());
        assertEquals(1, roster.size());
        assertEquals(keptPlayer.getId(), roster.getFirst().getPlayerId());
        assertEquals(MatchSide.HOME, roster.getFirst().getTeamSide());
        assertEquals(50L, roster.getFirst().getExternalTeamId());
        assertTrue(playerRepository.existsById(excludedPlayer.getId()));
    }

    @Test
    @DisplayName("LIVE 경기 늦은 등록은 기존 폴링에서 이벤트와 평점을 반복 반영한다")
    void lateLiveRegistrationContinuesNormalPolling() {
        Player player = savePlayer(EXTERNAL_PLAYER_ID, 50L, "Live Player");
        String externalFixtureId = "m8b-live";
        FixtureSnapshot liveSnapshot = snapshot(
                externalFixtureId, FixtureStatus.LIVE, NOW.minusSeconds(60));
        when(fixtureProvider.fetchByIds(List.of(externalFixtureId)))
                .thenReturn(Map.of(externalFixtureId, liveSnapshot));

        long fixtureId = syncService.registerFixture(request(
                externalFixtureId,
                new PlayerSelection(EXTERNAL_PLAYER_ID, MatchSide.HOME)));
        fixtureSaveService.snapshotOdds(
                fixtureId, new OddsQuote(2_000L, 3_500L, 4_000L), "API_FOOTBALL");
        when(matchStatProvider.normalize(any(Fixture.class), any(JsonNode.class)))
                .thenReturn(List.of(statLine(MatchSide.HOME, 7_400)));

        pollingScheduler.pollLiveFixtures();
        pollingScheduler.pollLiveFixtures();

        assertEquals(FixtureStatus.LIVE,
                fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(1L, eventRepository.count());
        assertEquals(player.getId(), eventRepository.findAll().getFirst().getPlayer().getId());
        verify(botContextFactory, times(2)).updateRating(
                eq(fixtureId), eq(EXTERNAL_PLAYER_ID), eq(50L), eq(7_400),
                any(String.class), eq(NOW));
        verify(dividendService, never()).onFullTime(anyLong(), anyLong());
    }

    @Test
    @DisplayName("FT 경기 늦은 등록은 종료 데이터를 저장하고 최종 확인 뒤 수동 원정으로 정산한다")
    void lateFinishedRegistrationReachesFinalCheckAndSettlement() {
        Player player = savePlayer(EXTERNAL_PLAYER_ID, 50L, "Finished Player");
        String externalFixtureId = "m8b-ft";
        FixtureSnapshot finishedSnapshot = snapshot(
                externalFixtureId, FixtureStatus.FINISHED, NOW.minusSeconds(3_600));
        when(fixtureProvider.fetchByIds(List.of(externalFixtureId)))
                .thenReturn(Map.of(externalFixtureId, finishedSnapshot));

        long fixtureId = syncService.registerFixture(request(
                externalFixtureId,
                new PlayerSelection(EXTERNAL_PLAYER_ID, MatchSide.AWAY)));
        fixtureSaveService.snapshotOdds(
                fixtureId, new OddsQuote(2_000L, 3_500L, 4_000L), "API_FOOTBALL");
        when(matchStatProvider.normalize(any(Fixture.class), any(JsonNode.class)))
                .thenReturn(List.of(statLine(MatchSide.HOME, 7_500)));

        pollingScheduler.pollLiveFixtures();

        Fixture finishedFixture = fixtureRepository.findById(fixtureId).orElseThrow();
        PlayerMatchStat firstSavedStat = matchStatRepository
                .findByFixtureIdAndPlayerId(fixtureId, player.getId()).orElseThrow();
        assertEquals(FixtureStatus.FINISHED, finishedFixture.getStatus());
        assertEquals(MatchSide.AWAY, firstSavedStat.getTeamSide());
        assertEquals(1L, eventRepository.count());
        verify(dividendService).onFullTime(fixtureId, player.getId());
        verify(botContextFactory).markFixtureClosing(fixtureId, NOW);

        FixtureSettlementService settlementService = settlementService();
        Set<Long> settleable = settlementService.finalCheck(List.of(fixtureId));
        settlementService.settleFixture(fixtureId);

        assertEquals(Set.of(fixtureId), settleable);
        assertEquals(MatchSide.AWAY, matchStatRepository
                .findByFixtureIdAndPlayerId(fixtureId, player.getId())
                .orElseThrow().getTeamSide());
        assertEquals(FixtureStatus.SETTLED,
                fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        verify(dividendService).settle(fixtureId, player.getId());
    }

    @Test
    @DisplayName("VOID 경기의 늦은 수기 odds는 상태를 복구해 다음 폴링에서 LIVE로 전환한다")
    void lateManualOddsRestoresVoidFixtureToPolling() {
        savePlayer(EXTERNAL_PLAYER_ID, 50L, "Void Player");
        String externalFixtureId = "m8b-void";
        FixtureSnapshot voidSnapshot = snapshot(
                externalFixtureId, FixtureStatus.VOID, NOW.minusSeconds(60));
        when(fixtureProvider.fetchByIds(List.of(externalFixtureId)))
                .thenReturn(Map.of(externalFixtureId, voidSnapshot));
        long fixtureId = syncService.registerFixture(request(
                externalFixtureId,
                new PlayerSelection(EXTERNAL_PLAYER_ID, MatchSide.HOME)));
        Fixture fixture = fixtureRepository.findById(fixtureId).orElseThrow();
        fixture.markVoid();
        fixtureRepository.saveAndFlush(fixture);

        fixtureSaveService.snapshotOddsAndRestoreVoid(
                fixtureId, new OddsQuote(2_000L, 3_500L, 4_000L), "MANUAL");
        FixtureSnapshot liveSnapshot = snapshot(
                externalFixtureId, FixtureStatus.LIVE, NOW.minusSeconds(60));
        when(fixtureProvider.fetchByIds(List.of(externalFixtureId)))
                .thenReturn(Map.of(externalFixtureId, liveSnapshot));
        when(matchStatProvider.normalize(any(Fixture.class), any(JsonNode.class)))
                .thenReturn(List.of(statLine(MatchSide.HOME, 7_100)));

        pollingScheduler.pollLiveFixtures();

        Fixture restored = fixtureRepository.findById(fixtureId).orElseThrow();
        assertEquals(FixtureStatus.LIVE, restored.getStatus());
        assertEquals("MANUAL", restored.getOddsSource());
    }

    private FixtureSettlementService settlementService() {
        return new FixtureSettlementService(
                fixtureRepository,
                listedPlayerRepository,
                playerRepository,
                matchStatRepository,
                dividendService,
                mock(MarketConfigService.class),
                fixtureProvider,
                matchStatProvider,
                eventProvider,
                statIngestService,
                syncService,
                mock(FeedAdminAlertService.class),
                new TransactionTemplate(transactionManager),
                clock);
    }

    private Player savePlayer(long externalPlayerId, long externalTeamId, String name) {
        return playerRepository.saveAndFlush(Player.builder()
                .externalPlayerId(externalPlayerId)
                .externalTeamId(externalTeamId)
                .name(name)
                .photoUrl(null)
                .team("Team " + externalTeamId)
                .position("FW")
                .marketValueEurM(100)
                .listingPrice(10_000L)
                .totalShares(10_000L)
                .es0BaselineMilli(20_000L)
                .dividendUnit(4_000L)
                .botIntensity(BotIntensity.OFF)
                .status(PlayerStatus.LISTED)
                .listedAt(NOW.minusSeconds(86_400))
                .build());
    }

    private void stubRegistrationSnapshot(
            String externalFixtureId,
            FixtureStatus status,
            Instant kickoffAt
    ) {
        FixtureSnapshot snapshot = snapshot(externalFixtureId, status, kickoffAt);
        when(fixtureProvider.fetchByIds(List.of(externalFixtureId)))
                .thenReturn(Map.of(externalFixtureId, snapshot));
    }

    private ApiFootballFixtureRegisterRequest request(
            String externalFixtureId,
            PlayerSelection... playerSelections
    ) {
        return new ApiFootballFixtureRegisterRequest(
                externalFixtureId, List.of(playerSelections));
    }

    private FixtureSnapshot snapshot(
            String externalFixtureId,
            FixtureStatus status,
            Instant kickoffAt
    ) {
        return new FixtureSnapshot(
                externalFixtureId,
                39L,
                "Premier League",
                50L,
                "Manchester City",
                42L,
                "Arsenal",
                kickoffAt,
                status,
                eventNode(),
                objectMapper.createArrayNode());
    }

    private JsonNode eventNode() {
        return objectMapper.readTree("""
                [{
                  "time": {"elapsed": 12, "extra": null},
                  "team": {"id": 50, "name": "Manchester City"},
                  "player": {"id": 276, "name": "Player"},
                  "assist": {"id": null, "name": null},
                  "type": "Goal",
                  "detail": "Normal Goal",
                  "comments": null
                }]
                """);
    }

    private StatLine statLine(MatchSide providerSide, int ratingMilli) {
        return new StatLine(
                EXTERNAL_PLAYER_ID,
                50L,
                90,
                1,
                0,
                ratingMilli,
                0,
                providerSide);
    }
}
