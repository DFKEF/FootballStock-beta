package com.dfkef.footballstock.feed.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest.PlayerSelection;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CurrentClubSnapshot;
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
import java.time.LocalDate;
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
@org.springframework.test.context.ActiveProfiles("test")
@org.springframework.context.annotation.Import({ApiFixtureLifecycleIntegrationTest.FinalCheckConfig.class,
        DividendService.class, com.dfkef.footballstock.economy.service.AccountTransactionService.class,
        com.dfkef.footballstock.player.service.StatScoreCalculator.class, FixtureSettlementService.class,
        FixtureRosterService.class, StatIngestService.class, EventIngestService.class, ApiFootballEventProvider.class})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class ApiFixtureLifecycleIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");
    private static final long EXTERNAL_PLAYER_ID = 276L;
    private static final String SCHEDULED_PROCESSOR_BEAN_NAME =
            org.springframework.scheduling.config.TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;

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

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    @Autowired
    private FixtureSettlementService connectedSettlementService;

    @Autowired
    private DividendService connectedDividendService;

    @Autowired
    private ApiFootballFixtureProvider connectedFixtureProvider;

    @Autowired
    private ApiFootballMatchStatProvider connectedStatProvider;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.dfkef.footballstock.user.service.NotificationService notificationService;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private ApiFootballFixtureProvider fixtureProvider;
    private ApiFootballMatchStatProvider matchStatProvider;
    private FixtureOddsProvider oddsProvider;
    private DividendService dividendService;
    private BotInputLifecycle botInputLifecycle;
    private ApplicationEventPublisher eventPublisher;
    private FixtureRosterService rosterService;
    private FixtureSaveService fixtureSaveService;
    private StatIngestService statIngestService;
    private ApiFootballEventProvider eventProvider;
    private APIbasedSyncService syncService;
    private LiveEventPollingScheduler pollingScheduler;

    @BeforeEach
    void setUp() {
        // 직접 폴링·정산하는 테스트에 백그라운드 @Scheduled 호출이 섞이지 않아야 한다.
        assertFalse(applicationContext.containsBean(SCHEDULED_PROCESSOR_BEAN_NAME));
        fixtureProvider = mock(ApiFootballFixtureProvider.class);
        matchStatProvider = mock(ApiFootballMatchStatProvider.class);
        oddsProvider = mock(FixtureOddsProvider.class);
        dividendService = mock(DividendService.class);
        botInputLifecycle = mock(BotInputLifecycle.class);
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
                rosterService, dividendService,
                org.mockito.Mockito.mock(com.dfkef.footballstock.economy.repository.DividendEntitlementRepository.class),
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class), clock);
        eventProvider = new ApiFootballEventProvider(eventRepository, eventIngestService);
        ApiFootballListingDataProvider listingDataProvider = mock(ApiFootballListingDataProvider.class);
        when(listingDataProvider.loadCurrentClubSnapshot()).thenReturn(
                new CurrentClubSnapshot(LocalDate.of(2026, 7, 24), Map.of(39L, 3)));
        when(listingDataProvider.fetchCurrentClub(anyLong(), any(), any()))
                .thenThrow(new IllegalStateException("Current club cannot be confirmed"));
        syncService = new APIbasedSyncService(
                fixtureRepository,
                fixtureSaveService,
                playerRepository,
                mock(com.dfkef.footballstock.player.repository.TeamRepository.class),
                competitionClassificationRepository,
                rosterService,
                fixtureProvider,
                listingDataProvider,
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
                botInputLifecycle,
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
        verify(botInputLifecycle, times(2)).updateRating(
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
        verify(botInputLifecycle).markFixtureClosing(fixtureId, NOW);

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
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void failedApiFinalCheckPaysNothingThenRetriesThroughRealDividendTransaction() {
        assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(connectedSettlementService));
        assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(connectedDividendService));
        Player player = savePlayer(776L, 50L, "Final check player");
        Fixture fixture = Fixture.builder()
                .provider("API_FOOTBALL").externalFixtureId("connected-final")
                .competition("Premier League").homeTeam("Home").awayTeam("Away")
                .homeExternalTeamId(50L).awayExternalTeamId(42L)
                .kickoffAt(NOW.minusSeconds(90_000)).status(FixtureStatus.LIVE).build();
        fixture.snapshotOdds(2_000L, 3_500L, 4_000L, 1_000L, 1_000L, "API_FOOTBALL", NOW.minusSeconds(90_000));
        fixture.finish(NOW.minusSeconds(86_401));
        fixtureRepository.saveAndFlush(fixture);
        long fixtureId = fixture.getId();
        long memberId = 7_700L;
        try {
            listedPlayerRepository.saveAndFlush(FixtureListedPlayer.builder()
                    .fixtureId(fixtureId).playerId(player.getId()).teamSide(MatchSide.HOME).externalTeamId(50L).build());
            jdbcTemplate.update("""
                    INSERT INTO member(id,email,password_hash,nickname,role,created_at)
                    VALUES (?,'final@test.local','hash','final-check','USER',?)
                    """, memberId, java.sql.Timestamp.from(NOW));
            jdbcTemplate.update("INSERT INTO wallet(member_id,balance,locked_balance,version) VALUES (?,0,0,0)", memberId);
            jdbcTemplate.update("""
                    INSERT INTO holding(member_id,player_id,quantity,locked_quantity,total_cost,version)
                    VALUES (?,?,7,3,0,0)
                    """, memberId, player.getId());
            matchStatRepository.saveAndFlush(PlayerMatchStat.builder().fixtureId(fixtureId).playerId(player.getId())
                    .minutes(90).goals(0).assists(0).ratingMilli(6_500).redCards(0).teamSide(MatchSide.HOME).build());
            connectedDividendService.onFullTime(fixtureId, player.getId());
            jdbcTemplate.update("UPDATE holding SET quantity=2,locked_quantity=0 WHERE member_id=? AND player_id=?",
                    memberId, player.getId());

            // 최종 API 실패는 FT 스탯과 보유량을 보존하고 지급하지 않는다.
            when(connectedFixtureProvider.fetchByIds(List.of("connected-final")))
                    .thenThrow(new IllegalStateException("API final check unavailable"));
            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> connectedSettlementService.finalCheck(List.of(fixtureId)));
            assertEquals("API final check unavailable", failure.getMessage());
            assertEquals(FixtureStatus.FINISHED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
            assertEquals(6_500, matchStatRepository.findByFixtureIdAndPlayerId(fixtureId, player.getId()).orElseThrow().getRatingMilli());
            assertEquals(0L, jdbcTemplate.queryForObject("SELECT balance FROM wallet WHERE member_id=?", Long.class, memberId));
            assertEquals(0L, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dividend_payout WHERE fixture_id=?", Long.class, fixtureId));

            // 장애 해제 후 최종 스탯으로 실제 배당·원장이 한 번만 커밋된다.
            var emptyEvents = objectMapper.readTree("[]");
            var response = new FixtureSnapshot("connected-final", 39L, "Premier League", 50L, "Home", 42L, "Away",
                    fixture.getKickoffAt(), FixtureStatus.FINISHED, emptyEvents, emptyEvents);
            org.mockito.Mockito.doReturn(Map.of("connected-final", response))
                    .when(connectedFixtureProvider).fetchByIds(List.of("connected-final"));
            when(connectedStatProvider.normalize(any(Fixture.class), any(JsonNode.class))).thenReturn(List.of(
                    new StatLine(776L, 50L, 90, 0, 0, 6_600, 0, MatchSide.HOME)));
            assertEquals(Set.of(fixtureId), connectedSettlementService.finalCheck(List.of(fixtureId)));
            connectedSettlementService.settleFixture(fixtureId);
            connectedSettlementService.settleFixture(fixtureId);
            assertEquals(FixtureStatus.SETTLED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
            assertEquals(48_000L, jdbcTemplate.queryForObject("SELECT balance FROM wallet WHERE member_id=?", Long.class, memberId));
            assertEquals(10L, jdbcTemplate.queryForObject("SELECT quantity_at_ft FROM dividend_entitlement WHERE fixture_id=? AND member_id=?",
                    Long.class, fixtureId, memberId));
            assertEquals(1L, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dividend_payout WHERE fixture_id=?", Long.class, fixtureId));
            assertEquals(0L, jdbcTemplate.queryForObject("SELECT SUM(cash_delta) FROM account_transaction WHERE reason='DIVIDEND'", Long.class));
            assertEquals(1L, jdbcTemplate.queryForObject("SELECT COUNT(DISTINCT group_id) FROM account_transaction WHERE reason='DIVIDEND'", Long.class));
        } finally {
            jdbcTemplate.execute("TRUNCATE TABLE account_transaction");
            jdbcTemplate.update("DELETE FROM dividend_payout WHERE fixture_id=?", fixtureId);
            jdbcTemplate.update("DELETE FROM dividend_entitlement WHERE fixture_id=?", fixtureId);
            jdbcTemplate.update("DELETE FROM player_match_event WHERE fixture_id=?", fixtureId);
            jdbcTemplate.update("DELETE FROM player_match_stat WHERE fixture_id=?", fixtureId);
            jdbcTemplate.update("DELETE FROM fixture_listed_player WHERE fixture_id=?", fixtureId);
            jdbcTemplate.update("DELETE FROM fixture WHERE id=?", fixtureId);
            jdbcTemplate.update("DELETE FROM holding WHERE member_id=?", memberId);
            jdbcTemplate.update("DELETE FROM wallet WHERE member_id=?", memberId);
            jdbcTemplate.update("DELETE FROM member WHERE id=?", memberId);
            jdbcTemplate.update("DELETE FROM player WHERE id=?", player.getId());
        }
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class FinalCheckConfig {
        @org.springframework.context.annotation.Bean
        Clock clock() { return Clock.fixed(NOW, ZoneOffset.UTC); }
        @org.springframework.context.annotation.Bean
        ApiFootballFixtureProvider fixtureProvider() { return mock(ApiFootballFixtureProvider.class); }
        @org.springframework.context.annotation.Bean
        ApiFootballMatchStatProvider statProvider() { return mock(ApiFootballMatchStatProvider.class); }
        @org.springframework.context.annotation.Bean
        APIbasedSyncService syncService() { return mock(APIbasedSyncService.class); }
        @org.springframework.context.annotation.Bean
        FeedAdminAlertService alertService() { return mock(FeedAdminAlertService.class); }
        @org.springframework.context.annotation.Bean
        MarketConfigService configService() {
            var config = mock(MarketConfigService.class);
            when(config.getLong("settlement_grace_minutes")).thenReturn(1_440L);
            return config;
        }
        @org.springframework.context.annotation.Bean
        TransactionTemplate transactionTemplate(PlatformTransactionManager manager) { return new TransactionTemplate(manager); }
        @org.springframework.context.annotation.Bean
        static org.springframework.beans.factory.config.BeanFactoryPostProcessor disableScheduledTicks() {
            return beanFactory -> {
                if (beanFactory instanceof org.springframework.beans.factory.support.BeanDefinitionRegistry registry
                        && registry.containsBeanDefinition(SCHEDULED_PROCESSOR_BEAN_NAME)) {
                    registry.removeBeanDefinition(SCHEDULED_PROCESSOR_BEAN_NAME);
                }
            };
        }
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
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class),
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
                .marketValueEurK(100_000)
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
