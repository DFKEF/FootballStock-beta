package com.dfkef.footballstock.feed.integration;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.bot.engine.BotEngine;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.service.BotSetupService;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.bot.strategy.FairValueCalculator;
import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.strategy.MomentumStrategy;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.bot.strategy.ValueInvestorStrategy;
import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.DividendEntitlement;
import com.dfkef.footballstock.economy.domain.DividendPayout;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.economy.service.TransactionReplayVerifier;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileReader;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileNormalizer;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.ReplayFixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.ReplayMatchStatProvider;
import com.dfkef.footballstock.feed.provider.ReplayProvider;
import com.dfkef.footballstock.feed.provider.ManualMatchStatProvider;
import com.dfkef.footballstock.feed.provider.dto.ManualStatSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.APIbasedSyncService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.feed.service.FixtureSaveService;
import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.feed.service.FixtureSettlementScheduler;
import com.dfkef.footballstock.feed.service.FixtureSettlementService;
import com.dfkef.footballstock.feed.service.ReplayBasedSyncService;
import com.dfkef.footballstock.feed.service.ReplayFixtureFileService;
import com.dfkef.footballstock.feed.service.StatIngestService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.HoldingId;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.market.service.MatchingEngine;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.service.OrderValidator;
import com.dfkef.footballstock.market.service.TradeSettler;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.provider.ListingDataProvider;
import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.service.Es0Calculator;
import com.dfkef.footballstock.player.service.HistoricalScoreNormalizer;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

/**
 * 5단계 마무리 검증 — 리플레이 픽스처 한 건으로 상장부터 배당까지를 실제 MySQL에서 한 번에 돌린다.
 * <p>
 * 조각별 계산은 단위 테스트가 이미 지키고 있으므로, 여기서는 <b>앞 단계의 산출물이 다음 단계의
 * 입력으로 실제로 흘러가는지</b>만 본다.
 * <ol>
 *   <li>상장 — {@code ListingService}가 종목 하나와 봇 41마리를 만든다
 *   <li>경기 등록 — 픽스처 JSON의 odds가 홈·원정 난이도 {@code w}로 동결된다 (D36)
 *   <li>이벤트·평점 — {@code ReplayProvider}가 경기 분에 맞춰 두 큐를 비운다
 *   <li>주문·체결 — 봇이 이벤트에 반응해 유저와 같은 주문 경로로 체결된다 (D9)
 *   <li>VAR — 취소 이벤트가 원본 득점을 덮어 활성 이벤트에서 사라진다
 *   <li>FT — 보유 스냅샷이 확정되고 최종 스탯이 저장된다 (D23/D45)
 *   <li>배당 — 정정 유예가 지난 뒤 {@code S × D × w}가 지급되고 거래 기록이 맞아떨어진다
 * </ol>
 * 리플레이는 결정론이어야 하므로 (D31) 시계를 테스트가 직접 밀고 스케줄러 틱도 직접 호출한다.
 * 경기 1분이 실제 10초가 되도록 6배속으로 재생한다. 봇 대기 때문에 목표 경기 분을 이미 지나쳤으면
 * 시계를 되돌리지 않고 현재 시점까지의 입력을 공급한다.
 */
@DataJpaTest
@org.springframework.test.context.ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        ReplayMarketFlowIntegrationTest.TestClockAndProviderConfig.class,
        MarketConfigService.class,
        AccountTransactionService.class,
        TransactionReplayVerifier.class,
        StatScoreCalculator.class,
        HistoricalScoreNormalizer.class,
        Es0Calculator.class,
        BotSetupService.class,
        com.dfkef.footballstock.bot.strategy.MarketMakerOrderPlanCalculator.class,
        com.dfkef.footballstock.bot.strategy.ValueForecastCalculator.class,
        com.dfkef.footballstock.bot.service.MarketMakerOrderManager.class,
        com.dfkef.footballstock.bot.service.ValueTradingCycleService.class,
        com.dfkef.footballstock.market.service.OrderExecutor.class,
        ListingService.class,
        OrderValidator.class,
        TradeSettler.class,
        MatchingEngine.class,
        OrderService.class,
        com.dfkef.footballstock.bot.service.BotOrderService.class,
        com.dfkef.footballstock.bot.service.BotDecisionService.class,
        BotExpectationCalculator.class,
        FairValueCalculator.class,
        ValueInvestorStrategy.class,
        MomentumStrategy.class,
        PanicStrategy.class,
        MarketMakerStrategy.class,
        BotContextFactory.class,
        BotInputLifecycle.class,
        BotEngine.class,
        FixtureWeightCalculator.class,
        DividendService.class,
        FixtureRosterService.class,
        StatIngestService.class,
        EventIngestService.class,
        com.dfkef.footballstock.feed.service.FeedAdminAlertService.class,
        ReplayFixtureFileReader.class,
        ReplayFixtureFileNormalizer.class,
        ApiFootballEventProvider.class,
        ReplayFixtureOddsProvider.class,
        ReplayMatchStatProvider.class,
        ApiFootballMatchStatProvider.class,
        FixtureSaveService.class,
        ReplayFixtureFileService.class,
        ReplayBasedSyncService.class,
        ReplayProvider.class,
        ManualMatchStatProvider.class,
        FixtureSettlementService.class,
        FixtureSettlementScheduler.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
class ReplayMarketFlowIntegrationTest {

    private static final long EXTERNAL_PLAYER_ID = 276L;
    private static final long LEAGUE_ID = 39L;
    private static final long TEAM_ID = 50L;
    private static final long TOTAL_SHARES = 10_000L;
    private static final long MARKET_MAKER_SHARE_PERCENT = 30L;
    private static final long LISTING_PRICE_PT = 5_000L;
    private static final String FIXTURE_FILE = "1208039.json";
    private static final String GOAL_EVENT_ID = "1208039|1|GOAL";
    private static final String VAR_CANCEL_EVENT_ID = "1208039|55|VAR_CANCEL";
    private static final Instant BASE_TIME = Instant.parse("2026-08-21T12:00:00Z");
    private static final long DIVIDEND_PLAYER_ID = 8_101L;
    private static final long DIVIDEND_MEMBER_ID = 8_201L;
    private static final LocalDate STRENGTH_DATE = LocalDate.parse("2026-07-31");

    /** 재생 배속 — 경기 1분이 실제 10초다. 반응 대기가 다음 이벤트를 넘어서지 않을 만큼 느리다. */
    private static final int SPEED_MULTIPLIER = 6;

    /** 경기 1분에 해당하는 실제 초. */
    private static final long SECONDS_PER_MATCH_MINUTE = 60L / SPEED_MULTIPLIER;

    /** 상장 시드의 최대 반응 지연 120초와 현재 결정론적 지터 0~59초를 모두 넘긴다. */
    private static final Duration REACTION_WINDOW = Duration.ofSeconds(180);

    /** 기본 하루 유예가 지난 첫 초를 재현한다. */
    private static final Duration GRACE_WINDOW = Duration.ofMinutes(1_440).plusSeconds(1);

    /** {@code @EnableScheduling}이 등록하는 내부 후처리기 빈 이름 — 이 테스트는 이 빈을 걷어낸다. */
    private static final String SCHEDULED_PROCESSOR_BEAN_NAME =
            org.springframework.scheduling.config.TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;

    /*
        V1이 account_transaction append-only 트리거를 만드는데, 컨테이너 기본 설정은
        바이너리 로깅이 켜진 채 SUPER 권한이 없어 트리거 생성이 거부된다 (MySQL 1419).
        서버 기동 플래그로 그 제한만 풀어 마이그레이션을 통과시킨다.
     */
    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private ListingService listingService;

    @Autowired
    private PlayerSeasonStatsProvider playerSeasonStatsProvider;

    @Autowired
    private ListingDataProvider listingDataProvider;

    @Autowired
    private ReplayBasedSyncService replayBasedSyncService;

    @Autowired
    private ReplayFixtureFileService replayFixtureFileService;

    @Autowired
    private ReplayProvider replayProvider;

    @Autowired
    private FixtureRosterService fixtureRosterService;

    @Autowired
    private BotEngine botEngine;

    @Autowired
    private FixtureSettlementScheduler fixtureSettlementScheduler;

    @Autowired
    private DividendService dividendService;

    @Autowired
    private FixtureSettlementService fixtureSettlementService;

    @Autowired
    private TransactionReplayVerifier replayVerifier;

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private BotConfigRepository botConfigRepository;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private FixtureRepository fixtureRepository;

    @Autowired
    private FixtureListedPlayerRepository fixtureListedPlayerRepository;

    @Autowired
    private PlayerMatchEventRepository eventRepository;

    @Autowired
    private PlayerMatchStatRepository playerMatchStatRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private TradeRepository tradeRepository;

    @Autowired
    private HoldingRepository holdingRepository;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private DividendEntitlementRepository entitlementRepository;

    @Autowired
    private DividendPayoutRepository payoutRepository;

    @Autowired
    private AccountTransactionRepository accountTransactionRepository;

    @Autowired
    private MutableClock clock;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    @Autowired
    private OrderService orderService;

    @Autowired
    private EventIngestService eventIngestService;

    @Autowired
    private ManualMatchStatProvider manualMatchStatProvider;

    @Autowired
    private FixtureSaveService fixtureSaveService;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.dfkef.footballstock.user.service.NotificationService notificationService;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private AccountTransactionService accountTransactionService;

    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
    private StatScoreCalculator statScoreCalculator;

    @BeforeEach
    void setUp() {
        assertFalse(applicationContext.containsBean(SCHEDULED_PROCESSOR_BEAN_NAME));
        clock.moveTo(BASE_TIME);
        clearDatabase();
        insertMarketConfigSeed();
        insertCompetitionCatalog();
    }

    @Test
    @DisplayName("리플레이 경기 한 건이 상장·봇·이벤트·평점·체결·VAR·FT를 지나 배당까지 흐른다")
    void replaysOneFixtureFromListingToDividend() {

        /*
            1단계: 선수를 상장하고 그 종목의 봇 41마리를 함께 세운다.
                  이후 모든 단계는 여기서 나온 종목 하나 위에서 벌어진다
         */
        long playerId = listingService.listPlayer(new ListingRequest(
                EXTERNAL_PLAYER_ID,
                "Erling Haaland",
                "https://media.api-sports.io/football/players/276.png",
                "Manchester City",
                "FW",
                50_000
        ), playerSeasonStatsProvider, listingDataProvider).playerId();
        Player listedPlayer = playerRepository.findById(playerId).orElseThrow();
        List<BotConfig> activeBotList = botConfigRepository
                .findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE);
        long marketMakerId = marketMakerId(activeBotList);
        long marketMakerInitialShares =
                listedPlayer.getTotalShares() * MARKET_MAKER_SHARE_PERCENT / 100L / 2L;

        assertAll("상장",
                () -> assertEquals(PlayerStatus.LISTED, listedPlayer.getStatus()),
                () -> assertEquals(LISTING_PRICE_PT, listedPlayer.getListingPrice()),
                () -> assertEquals(TOTAL_SHARES, listedPlayer.getTotalShares()),
                () -> assertEquals(10_000L, listedPlayer.getEs0BaselineMilli()),
                () -> assertEquals(1_000L, listedPlayer.getDividendUnit()),
                () -> assertEquals(41, activeBotList.size()),
                () -> assertEquals(marketMakerInitialShares, holdingQuantity(marketMakerId, playerId))
        );

        /*
            2단계: 픽스처 파일을 업로드로 보관하고 그 파일로 경기를 등록한다.
                  파일에 구워진 odds가 홈·원정 난이도 w로 동결되어야 배당까지 갈 수 있다 (D36)
         */
        String storedFixtureFileName = replayFixtureFileService.upload(
                replayFixtureUpload(),
                new OddsQuote(1_500, 4_500, 7_000)
        );
        long fixtureId = replayBasedSyncService.prepareFromFixtureFile(storedFixtureFileName);
        Fixture registeredFixture = fixtureRepository.findById(fixtureId).orElseThrow();

        assertAll("경기 등록",
                () -> assertEquals(FIXTURE_FILE, storedFixtureFileName),
                () -> assertEquals(FixtureStatus.SCHEDULED, registeredFixture.getStatus()),
                () -> assertEquals("REPLAY", registeredFixture.getOddsSource()),
                () -> assertEquals(507L, registeredFixture.getHomeDifficultyWeightMilli()),
                () -> assertEquals(1_421L, registeredFixture.getAwayDifficultyWeightMilli())
        );

        /*
            3단계: 배당 대상 명단을 등록하고 재생을 시작한다.
                  명단이 있어야 결장 행과 정산 대상이 정해진다 (D26)
         */
        fixtureRosterService.register(fixtureId, List.of(
                new RosterEntry(EXTERNAL_PLAYER_ID, TEAM_ID, MatchSide.HOME)));
        // 첫 엔진 틱에서 근거 관리 시작 시각을 저장한다. 이후 들어온 사건만 새 기회로 판단하는 현재 계약이다.
        botEngine.tick();
        assertEquals(0L, tradeRepository.count());
        Instant replayStartedAt = clock.instant();
        replayProvider.start(fixtureId, SPEED_MULTIPLIER);

        assertAll("재생 시작",
                () -> assertEquals(1, fixtureListedPlayerRepository
                        .findByFixtureIdOrderByPlayerIdAsc(fixtureId).size()),
                () -> assertEquals(FixtureStatus.LIVE,
                        fixtureRepository.findById(fixtureId).orElseThrow().getStatus())
        );

        /*
            4단계: 경기 1분까지 재생해 첫 평점과 득점 이벤트를 내보낸다.
                  상장 종목의 이벤트라면 선수 행에 연결되어야 한다 (D48)
         */
        replayToMatchMinute(replayStartedAt, 1L);
        PlayerMatchEvent goalEvent = storedEvent(GOAL_EVENT_ID);

        assertAll("이벤트 수신",
                () -> assertEquals(EventType.GOAL, goalEvent.getEventType()),
                () -> assertEquals(playerId, goalEvent.getPlayer().getId()),
                () -> assertEquals(fixtureId, goalEvent.getFixture().getId()),
                () -> assertEquals(1, goalEvent.getVersion())
        );

        /*
            5단계: 반응 지연이 지난 뒤 봇을 한 바퀴 돌린다.
                  시장조성 봇의 매도 호가에 공포형 봇의 안도 매수가 부딪혀 체결이 생긴다
         */
        letBotsReact();
        List<Trade> tradeList = tradeRepository.findAll();

        assertAll("주문·체결",
                () -> assertTrue(orderRepository.count() > 0L),
                () -> assertFalse(tradeList.isEmpty()),
                () -> assertTrue(tradeList.stream()
                        .allMatch(trade -> Objects.equals(playerId, trade.getPlayerId()))),
                () -> assertTrue(holdingQuantity(marketMakerId, playerId) < marketMakerInitialShares)
        );

        /*
            6단계: 경기 40분의 두 번째 평점을 내보내고 다시 한 바퀴 돌린다.
                  평점은 이벤트와 다른 채널이라 두 큐가 함께 도는지는 여기서만 확인된다
         */
        replayToMatchMinute(replayStartedAt, 40L);
        letBotsReact();

        /*
            7단계: 경기 55분의 VAR 취소를 내보낸다.
                  취소 행이 원본 득점을 덮어 활성 이벤트에서 원본이 사라져야 한다
         */
        replayToMatchMinute(replayStartedAt, 55L);
        PlayerMatchEvent varCancelEvent = storedEvent(VAR_CANCEL_EVENT_ID);
        List<String> activeExternalEventIdList = eventRepository
                .findActiveEventsByFixtureIdAndProvider(fixtureId, "REPLAY").stream()
                .map(PlayerMatchEvent::getExternalEventId)
                .toList();

        assertAll("VAR 정정",
                () -> assertEquals(EventType.VAR_CANCEL, varCancelEvent.getEventType()),
                () -> assertEquals(2, varCancelEvent.getVersion()),
                () -> assertEquals(goalEvent.getId(), varCancelEvent.getSupersedesEvent().getId()),
                () -> assertFalse(activeExternalEventIdList.contains(GOAL_EVENT_ID)),
                () -> assertTrue(activeExternalEventIdList.contains(VAR_CANCEL_EVENT_ID))
        );

        letBotsReact();

        /*
            8단계: 남은 이벤트까지 재생해 경기를 끝낸다.
                  두 큐가 모두 비면 최종 스탯 저장과 FT 처리가 같은 틱에서 이어진다
         */
        Map<Long, Long> cashBeforeFt = walletRepository.findAll().stream().collect(Collectors.toMap(
                Wallet::getMemberId, wallet -> wallet.getBalance() + wallet.getLockedBalance()));
        long transactionRowsBeforeFt = accountTransactionRepository.count();
        replayToMatchMinute(replayStartedAt, 90L);
        Fixture finishedFixture = fixtureRepository.findById(fixtureId).orElseThrow();
        PlayerMatchStat finalStat = playerMatchStatRepository
                .findByFixtureIdAndPlayerId(fixtureId, playerId).orElseThrow();
        List<DividendEntitlement> entitlementList =
                entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, playerId);
        DividendPayout ftPayout = requirePayout(fixtureId, playerId);
        List<Map<String, Object>> ftPayoutSnapshot = payoutSnapshot(fixtureId);
        long heldSharesAtFullTime = holdingRepository.findHoldersForDividendSnapshot(playerId).stream()
                .mapToLong(holding -> holding.getQuantity() + holding.getLockedQuantity())
                .sum();

        assertAll("FT",
                () -> assertEquals(FixtureStatus.FINISHED, finishedFixture.getStatus()),
                () -> assertEquals(clock.instant(), finishedFixture.getFinishedAt()),
                () -> assertEquals(0, finalStat.getGoals()),
                () -> assertEquals(1, finalStat.getAssists()),
                () -> assertEquals(90, finalStat.getMinutes()),
                () -> assertEquals(7_800, finalStat.getRatingMilli()),
                () -> assertEquals(0, finalStat.getRedCards()),
                () -> assertEquals(MatchSide.HOME, finalStat.getTeamSide()),
                () -> assertEquals(8_600L, ftPayout.getStatScoreMilli()),
                () -> assertEquals(4_360L, ftPayout.getPerShareAmount()),
                () -> assertNull(ftPayout.getSettledAt()),
                () -> assertEquals(transactionRowsBeforeFt, accountTransactionRepository.count()),
                () -> assertEquals(cashBeforeFt, walletRepository.findAll().stream().collect(Collectors.toMap(
                        Wallet::getMemberId, wallet -> wallet.getBalance() + wallet.getLockedBalance()))),
                () -> assertFalse(entitlementList.isEmpty()),
                () -> assertEquals(heldSharesAtFullTime, entitlementList.stream()
                        .mapToLong(DividendEntitlement::getQuantityAtFt)
                        .sum())
        );

        // 잠긴 매도 주식도 지급 대상에 포함하며, 반복 FT는 첫 스냅샷을 바꾸지 않는다.
        assertTrue(holdingRepository.findHoldersForDividendSnapshot(playerId).stream()
                .anyMatch(holding -> holding.getLockedQuantity() > 0L));
        Map<Long, Long> ftQuantityByMember = entitlementList.stream().collect(Collectors.toMap(
                entitlement -> entitlement.getMember().getId(), DividendEntitlement::getQuantityAtFt));
        long changedMemberId = activeBotList.stream()
                .filter(bot -> bot.getStrategy() != BotStrategyType.MM)
                .mapToLong(BotConfig::getBotId).filter(id -> holdingQuantity(id, playerId) > 0L)
                .findFirst().orElseThrow();
        orderService.cancelActiveOrders(changedMemberId, playerId);
        long quantityBeforeTrade = holdingQuantity(changedMemberId, playerId);
        long marketAsk = jdbcTemplate.queryForObject(
                "SELECT MIN(price) FROM orders WHERE player_id=? AND side='SELL' AND status IN ('NEW','PARTIALLY_FILLED')",
                Long.class, playerId);
        orderService.placeOrder(changedMemberId, new com.dfkef.footballstock.market.dto.OrderRequest(
                playerId, com.dfkef.footballstock.market.domain.OrderSide.BUY, marketAsk, 1L));
        assertEquals(quantityBeforeTrade + 1L, holdingQuantity(changedMemberId, playerId));
        eventIngestService.onFullTime(fixtureId);
        assertEquals(finishedFixture.getFinishedAt(), fixtureRepository.findById(fixtureId).orElseThrow().getFinishedAt());
        assertEquals(ftQuantityByMember, entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, playerId).stream()
                .collect(Collectors.toMap(entitlement -> entitlement.getMember().getId(), DividendEntitlement::getQuantityAtFt)));
        assertEquals(ftPayoutSnapshot, payoutSnapshot(fixtureId));

        /*
            9단계: 정정 유예가 지난 뒤 정산 스케줄러를 돌린다.
                  최종 스탯의 S에 난이도 w와 배당 단가 D를 곱한 금액이 FT 보유량만큼 지급된다
         */
        Map<Long, Long> cashBeforeSettlementMap = walletCashMap(entitlementList);
        clock.moveTo(finishedFixture.getFinishedAt().plus(Duration.ofMinutes(1_440)).minusSeconds(1));
        fixtureSettlementScheduler.tick();
        assertEquals(FixtureStatus.FINISHED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(ftPayoutSnapshot, payoutSnapshot(fixtureId));
        assertEquals(cashBeforeSettlementMap, walletCashMap(entitlementList));

        clock.moveTo(finishedFixture.getFinishedAt().plus(Duration.ofMinutes(1_440)));
        fixtureSettlementScheduler.tick();
        assertEquals(ftPayoutSnapshot, payoutSnapshot(fixtureId));
        assertEquals(cashBeforeSettlementMap, walletCashMap(entitlementList));

        clock.moveTo(finishedFixture.getFinishedAt().plus(GRACE_WINDOW));
        long ledgerRowsBefore = accountTransactionRepository.count();
        java.util.concurrent.atomic.AtomicBoolean failOnce = new java.util.concurrent.atomic.AtomicBoolean(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            List<com.dfkef.footballstock.economy.dto.EntryLine> lines = invocation.getArgument(1);
            if (lines.stream().anyMatch(line -> line.reason() == TransactionReason.DIVIDEND)
                    && failOnce.getAndSet(false)) {
                throw new IllegalStateException("dividend ledger write failed after insert");
            }
            return result;
        }).when(accountTransactionService).record(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList());
        fixtureSettlementScheduler.tick();
        assertEquals(FixtureStatus.FINISHED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(ftPayoutSnapshot, payoutSnapshot(fixtureId));
        assertEquals(ledgerRowsBefore, accountTransactionRepository.count());
        assertEquals(cashBeforeSettlementMap, walletCashMap(entitlementList));
        clock.moveTo(clock.instant().plus(Duration.ofMinutes(5)));
        fixtureSettlementScheduler.tick();

        Fixture settledFixture = fixtureRepository.findById(fixtureId).orElseThrow();
        DividendPayout payout = payoutRepository.findAll().stream()
                .filter(row -> Objects.equals(fixtureId, row.getFixtureId()))
                .filter(row -> Objects.equals(playerId, row.getPlayerId()))
                .findFirst()
                .orElseThrow();
        // 출전 1,000 + 도움 5,000 + (7,800 - 6,500) × 2 = 8,600milli.
        // floor(8,600 × 홈 w 507 / 1,000) = 4,360milli, D 1,000unit이므로 주당 4,360unit.
        long expectedStatScoreMilli = 8_600L;
        long expectedPerShareAmount = 4_360L;
        Map<Long, Long> cashAfterSettlementMap = walletCashMap(entitlementList);
        List<AccountTransaction> dividendRowList = accountTransactionRepository.findAll().stream()
                .filter(row -> row.getReason() == TransactionReason.DIVIDEND)
                .toList();

        assertAll("배당",
                () -> assertEquals(FixtureStatus.SETTLED, settledFixture.getStatus()),
                () -> assertEquals(ftPayout.getId(), payout.getId()),
                () -> assertEquals(expectedStatScoreMilli, payout.getStatScoreMilli()),
                () -> assertEquals(expectedPerShareAmount, payout.getPerShareAmount()),
                () -> assertEquals(clock.instant(), payout.getSettledAt()),
                () -> entitlementList.forEach(entitlement -> {
                    long entitledMemberId = entitlement.getMember().getId();
                    assertEquals(
                            cashBeforeSettlementMap.get(entitledMemberId)
                                    + entitlement.getQuantityAtFt() * expectedPerShareAmount,
                            cashAfterSettlementMap.get(entitledMemberId),
                            () -> "memberId=" + entitledMemberId
                                    + " quantityAtFt=" + entitlement.getQuantityAtFt()
                                    + " perShare=" + expectedPerShareAmount
                                    + " before=" + cashBeforeSettlementMap.get(entitledMemberId)
                                    + " after=" + cashAfterSettlementMap.get(entitledMemberId));
                }),
                () -> assertEquals(0L,
                        dividendRowList.stream().mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(1L,
                        dividendRowList.stream().map(AccountTransaction::getGroupId).distinct().count()),
                () -> assertTrue(dividendRowList.stream()
                        .allMatch(row -> payout.getId().equals(row.getRefId())))
        );

        fixtureSettlementScheduler.tick();
        eventIngestService.onFullTime(fixtureId);
        assertEquals(1L, payoutRepository.count());
        assertEquals(cashAfterSettlementMap, walletCashMap(entitlementList));
        assertEquals(dividendRowList.size(), accountTransactionRepository.findAll().stream()
                .filter(row -> row.getReason() == TransactionReason.DIVIDEND).count());

        /*
            10단계: 상장부터 배당까지 쌓인 거래 기록이 실제 자산과 어긋나지 않는지 재생 검증한다.
         */
        IntegrityReport report = replayVerifier.verify();
        assertTrue(report.consistent(), () -> "mismatches=" + report.mismatches());
    }

    @Test
    @DisplayName("같은 경기의 두 번째 선수 지급 실패는 첫 지급까지 롤백하고 5분 뒤 한 번만 재정산한다")
    void secondPlayerLedgerFailureRollsBackWholeFixtureBeforeIdempotentRetry() {
        assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(fixtureSettlementService));
        assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(dividendService));
        assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(accountTransactionService));
        long firstPlayerId = 7_101L;
        long secondPlayerId = 7_102L;
        long firstMemberId = 7_201L;
        long secondMemberId = 7_202L;
        insertDividendPlayer(firstPlayerId, 50L, 2_000L);
        insertDividendPlayer(secondPlayerId, 42L, 3_000L);
        for (long memberId : List.of(firstMemberId, secondMemberId)) {
            jdbcTemplate.update("""
                    INSERT INTO member(id,email,password_hash,nickname,role,created_at)
                    VALUES (?,?,'hash',?,'USER',?)
                    """, memberId, "dividend-" + memberId + "@test.local", "dividend-" + memberId,
                    Timestamp.from(BASE_TIME));
            jdbcTemplate.update("INSERT INTO wallet(member_id,balance,locked_balance,version) VALUES (?,?,0,0)",
                    memberId, memberId == firstMemberId ? 1_000L : 2_000L);
        }
        jdbcTemplate.update("""
                INSERT INTO holding(member_id,player_id,quantity,locked_quantity,total_cost,version)
                VALUES (?,?,2,1,0,0),(?,?,4,1,0,0)
                """, firstMemberId, firstPlayerId, secondMemberId, secondPlayerId);
        Fixture fixture = Fixture.builder().provider("REPLAY").externalFixtureId("two-player-rollback")
                .competition("Premier League").homeTeam("Home").awayTeam("Away")
                .homeExternalTeamId(50L).awayExternalTeamId(42L)
                .kickoffAt(BASE_TIME.minusSeconds(5_400)).status(FixtureStatus.LIVE).build();
        fixture.snapshotOdds(2_000L, 3_500L, 4_000L, 1_000L, 1_000L, "REPLAY", BASE_TIME.minusSeconds(5_401));
        fixtureRepository.saveAndFlush(fixture);
        long fixtureId = fixture.getId();
        fixtureRosterService.register(fixtureId, List.of(
                new RosterEntry(firstPlayerId, 50L, MatchSide.HOME),
                new RosterEntry(secondPlayerId, 42L, MatchSide.AWAY)));
        playerMatchStatRepository.saveAllAndFlush(List.of(
                PlayerMatchStat.builder().fixtureId(fixtureId).playerId(firstPlayerId)
                        .minutes(90).goals(0).assists(0).ratingMilli(6_600).redCards(0).teamSide(MatchSide.HOME).build(),
                PlayerMatchStat.builder().fixtureId(fixtureId).playerId(secondPlayerId)
                        .minutes(90).goals(1).assists(0).ratingMilli(6_500).redCards(0).teamSide(MatchSide.AWAY).build()));
        eventIngestService.onFullTime(fixtureId);
        long firstPayoutId = requirePayout(fixtureId, firstPlayerId).getId();
        assertNull(requirePayout(fixtureId, secondPlayerId).getSettledAt());
        // FT와 다른 가계산을 별도 커밋해, 롤백이 최신 정정값을 보존하는지 확인한다.
        manualMatchStatProvider.submitStats(fixtureId, new ManualStatSnapshot("two-player-correction", List.of(
                new StatLine(firstPlayerId, 50L, 90, 0, 0, 6_800, 0, MatchSide.HOME),
                new StatLine(secondPlayerId, 42L, 90, 1, 0, 6_500, 0, MatchSide.AWAY))));
        DividendPayout corrected = requirePayout(fixtureId, firstPlayerId);
        assertEquals(firstPayoutId, corrected.getId());
        assertEquals(1_600L, corrected.getStatScoreMilli());
        assertEquals(3_200L, corrected.getPerShareAmount());
        assertNull(corrected.getSettledAt());
        List<Map<String, Object>> payoutsBefore = payoutSnapshot(fixtureId);
        assertEquals(2, payoutsBefore.size());
        List<Map<String, Object>> entitlementsBefore = jdbcTemplate.queryForList("""
                SELECT fixture_id,player_id,member_id,quantity_at_ft FROM dividend_entitlement
                WHERE fixture_id=? ORDER BY player_id,member_id
                """, fixtureId);
        assertEquals(2, entitlementsBefore.size());
        assertEquals(3L, entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, firstPlayerId).getFirst().getQuantityAtFt());
        assertEquals(5L, entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, secondPlayerId).getFirst().getQuantityAtFt());
        Map<Long, Long> cashBefore = Map.of(firstMemberId, 1_000L, secondMemberId, 2_000L);
        long ledgerRowsBefore = accountTransactionRepository.count();
        java.util.concurrent.atomic.AtomicInteger dividendWrites = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean failOnce = new java.util.concurrent.atomic.AtomicBoolean(true);
        org.mockito.Mockito.doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            List<com.dfkef.footballstock.economy.dto.EntryLine> lines = invocation.getArgument(1);
            if (lines.stream().anyMatch(line -> line.reason() == TransactionReason.DIVIDEND)) {
                int writeNumber = dividendWrites.incrementAndGet();
                if (writeNumber == 2 && failOnce.getAndSet(false)) {
                    // 오류 전에 두 실제 지급과 거래 기록 INSERT가 같은 트랜잭션 안에 존재했음을 확인한다.
                    assertEquals(Map.of(firstMemberId, 10_600L, secondMemberId, 137_000L),
                            walletCashMap(entitlementRepository.findAll()));
                    assertEquals(ledgerRowsBefore + 4L, accountTransactionRepository.count());
                    assertEquals(2L, payoutRepository.count());
                    assertEquals(2L, jdbcTemplate.queryForObject(
                            "SELECT COUNT(*) FROM dividend_payout WHERE fixture_id=? AND settled_at IS NOT NULL",
                            Long.class, fixtureId));
                    throw new IllegalStateException("second player ledger failed after both payouts were written");
                }
            }
            return result;
        }).when(accountTransactionService).record(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyList());

        clock.moveTo(BASE_TIME.plus(GRACE_WINDOW));
        fixtureSettlementScheduler.tick();
        assertEquals(2, dividendWrites.get());
        assertEquals(FixtureStatus.FINISHED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(cashBefore, walletCashMap(entitlementRepository.findAll()));
        assertEquals(ledgerRowsBefore, accountTransactionRepository.count());
        assertEquals(payoutsBefore, payoutSnapshot(fixtureId));
        assertEquals(entitlementsBefore, jdbcTemplate.queryForList("""
                SELECT fixture_id,player_id,member_id,quantity_at_ft FROM dividend_entitlement
                WHERE fixture_id=? ORDER BY player_id,member_id
                """, fixtureId));

        clock.advance(Duration.ofMinutes(5).minusSeconds(1));
        fixtureSettlementScheduler.tick();
        assertEquals(2, dividendWrites.get());
        assertEquals(cashBefore, walletCashMap(entitlementRepository.findAll()));
        clock.advance(Duration.ofSeconds(1));
        fixtureSettlementScheduler.tick();
        // 정정한 첫 선수 S=1,600milli, D=2,000 → 3,200unit × FT3. 둘째 S=9,000 → 27,000unit × FT5.
        Map<Long, Long> cashAfter = Map.of(firstMemberId, 10_600L, secondMemberId, 137_000L);
        assertEquals(cashAfter, walletCashMap(entitlementRepository.findAll()));
        assertEquals(FixtureStatus.SETTLED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(4, dividendWrites.get());
        assertEquals(2L, payoutRepository.count());
        assertEquals(payoutsBefore.stream().map(row -> row.get("id")).toList(),
                payoutSnapshot(fixtureId).stream().map(row -> row.get("id")).toList());
        assertEquals(Map.of(firstPlayerId, 3_200L, secondPlayerId, 27_000L), payoutRepository.findAll().stream()
                .collect(Collectors.toMap(DividendPayout::getPlayerId, DividendPayout::getPerShareAmount)));
        assertEquals(ledgerRowsBefore + 4L, accountTransactionRepository.count());
        assertEquals(0L, jdbcTemplate.queryForObject("SELECT SUM(cash_delta) FROM account_transaction", Long.class));
        assertEquals(2L, jdbcTemplate.queryForObject("SELECT COUNT(DISTINCT group_id) FROM account_transaction", Long.class));
        assertEquals(List.of(0L, 0L), jdbcTemplate.queryForList(
                "SELECT SUM(cash_delta) FROM account_transaction GROUP BY group_id", Long.class));

        fixtureSettlementScheduler.tick();
        fixtureSettlementService.settleFixture(fixtureId);
        eventIngestService.onFullTime(fixtureId);
        assertEquals(cashAfter, walletCashMap(entitlementRepository.findAll()));
        assertEquals(4, dividendWrites.get());
        assertEquals(2L, payoutRepository.count());
        assertEquals(ledgerRowsBefore + 4L, accountTransactionRepository.count());
        assertEquals(entitlementsBefore, jdbcTemplate.queryForList("""
                SELECT fixture_id,player_id,member_id,quantity_at_ft FROM dividend_entitlement
                WHERE fixture_id=? ORDER BY player_id,member_id
                """, fixtureId));
    }

    @Test
    @DisplayName("수기 FT 가계산은 지급하지 않고 정정 후에도 같은 ID와 FT 10주로 정산한다")
    void manualCorrectionRefreshesProvisionalAmountAndPreservesFullTimeQuantity() {
        long fixtureId = prepareDividendFixture(true, true, true);
        eventIngestService.onFullTime(fixtureId);
        DividendPayout initial = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        assertEquals(1_000L, initial.getStatScoreMilli());
        assertEquals(100L, initial.getPerShareAmount());
        assertNull(initial.getSettledAt());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());
        assertEquals(10L, entitlementRepository.findByFixtureIdAndPlayerId(
                fixtureId, DIVIDEND_PLAYER_ID).getFirst().getQuantityAtFt());
        assertStoredPreview(fixtureId, 1_000L, 100L, FixtureStatus.FINISHED, null);

        // FT 이후 수량은 줄여도 정정은 금액만 바꾸어야 한다.
        jdbcTemplate.update("UPDATE holding SET quantity=2,locked_quantity=0 WHERE member_id=? AND player_id=?",
                DIVIDEND_MEMBER_ID, DIVIDEND_PLAYER_ID);
        submitManualStats(fixtureId, 90, 6_600);
        DividendPayout corrected = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        assertEquals(initial.getId(), corrected.getId());
        assertEquals(1_200L, corrected.getStatScoreMilli());
        assertEquals(120L, corrected.getPerShareAmount());
        assertNull(corrected.getSettledAt());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());

        clock.advance(GRACE_WINDOW);
        fixtureSettlementScheduler.tick();
        DividendPayout completed = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        assertEquals(initial.getId(), completed.getId());
        assertEquals(clock.instant(), completed.getSettledAt());
        assertEquals(2_200L, dividendWalletBalance());
        assertEquals(2L, accountTransactionRepository.count());
        assertEquals(0L, jdbcTemplate.queryForObject(
                "SELECT SUM(cash_delta) FROM account_transaction WHERE ref_id=?", Long.class, completed.getId()));
        assertEquals(1L, jdbcTemplate.queryForObject(
                "SELECT COUNT(DISTINCT group_id) FROM account_transaction WHERE ref_id=?", Long.class, completed.getId()));
        assertStoredPreview(fixtureId, 1_200L, 120L, FixtureStatus.SETTLED, clock.instant());

        // 지급 이후 수기 입력은 완료된 배당을 다시 미지급으로 만들지 않는다.
        List<Map<String, Object>> completedSnapshot = payoutSnapshot(fixtureId);
        submitManualStats(fixtureId, 90, 7_500);
        fixtureSettlementService.settleFixture(fixtureId);
        assertEquals(completedSnapshot, payoutSnapshot(fixtureId));
        assertEquals(2_200L, dividendWalletBalance());
        assertEquals(2L, accountTransactionRepository.count());
    }

    @ParameterizedTest(name = "missingStats={0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("FT 자료 결측은 가짜 0원으로 저장하지 않고 스탯·odds 보완 시 같은 수량으로 가계산한다")
    void missingInputsCreateProvisionalOnlyAfterStatsOrOddsAreFilled(boolean missingStats) {
        long fixtureId = prepareDividendFixture(!missingStats, missingStats, true);
        eventIngestService.onFullTime(fixtureId);
        assertTrue(payoutRepository.findByFixtureIdAndPlayerId(fixtureId, DIVIDEND_PLAYER_ID).isEmpty());
        assertEquals(10L, entitlementRepository.findByFixtureIdAndPlayerId(
                fixtureId, DIVIDEND_PLAYER_ID).getFirst().getQuantityAtFt());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());

        fixtureSettlementService.holdSettlement(fixtureId);
        assertStoredPreview(fixtureId, null, null, FixtureStatus.SETTLEMENT_HELD, null);
        jdbcTemplate.update("UPDATE holding SET quantity=1,locked_quantity=0 WHERE member_id=? AND player_id=?",
                DIVIDEND_MEMBER_ID, DIVIDEND_PLAYER_ID);
        if (missingStats) {
            submitManualStats(fixtureId, 90, 6_500);
        } else {
            // 세 odds가 모두 3.0이면 r=4/9, w=1.000이다.
            fixtureSaveService.snapshotOddsAndRestoreVoid(
                    fixtureId, new OddsQuote(3_000L, 3_000L, 3_000L), "MANUAL");
        }
        DividendPayout filled = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        assertEquals(1_000L, filled.getStatScoreMilli());
        assertEquals(100L, filled.getPerShareAmount());
        assertNull(filled.getSettledAt());
        assertEquals(FixtureStatus.SETTLEMENT_HELD,
                fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(10L, entitlementRepository.findByFixtureIdAndPlayerId(
                fixtureId, DIVIDEND_PLAYER_ID).getFirst().getQuantityAtFt());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());
        assertStoredPreview(fixtureId, 1_000L, 100L, FixtureStatus.SETTLEMENT_HELD, null);
    }

    @ParameterizedTest(name = "oddsAvailableAtFt={0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("FT 보유자 0명은 기존 명단 보완과 늦은 odds 이후에도 후발 매수자를 지급 대상으로 넣지 않는다")
    void existingRosterWithNoFullTimeHoldersNeverCapturesLaterBuyers(boolean oddsAvailableAtFt) {
        long fixtureId = prepareDividendFixture(true, oddsAvailableAtFt, false);
        eventIngestService.onFullTime(fixtureId);
        assertTrue(entitlementRepository.findByFixtureIdAndPlayerId(
                fixtureId, DIVIDEND_PLAYER_ID).isEmpty());
        jdbcTemplate.update("""
                INSERT INTO holding(member_id,player_id,quantity,locked_quantity,total_cost,version)
                VALUES (?,?,2,0,0,0)
                """, DIVIDEND_MEMBER_ID, DIVIDEND_PLAYER_ID);
        eventIngestService.onFullTime(fixtureId);
        fixtureSettlementService.supplementPlayer(fixtureId, DIVIDEND_PLAYER_ID, MatchSide.HOME);
        assertTrue(entitlementRepository.findByFixtureIdAndPlayerId(
                fixtureId, DIVIDEND_PLAYER_ID).isEmpty(), "빈 FT 수량은 미처리 수량이 아닙니다");
        if (!oddsAvailableAtFt) {
            fixtureSaveService.snapshotOddsAndRestoreVoid(
                    fixtureId, new OddsQuote(3_000L, 3_000L, 3_000L), "MANUAL");
        }
        DividendPayout pending = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        assertNull(pending.getSettledAt());
        clock.advance(GRACE_WINDOW);
        fixtureSettlementScheduler.tick();
        assertEquals(pending.getId(), requirePayout(fixtureId, DIVIDEND_PLAYER_ID).getId());
        assertNotNull(requirePayout(fixtureId, DIVIDEND_PLAYER_ID).getSettledAt());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());
    }

    @Test
    @DisplayName("실제 결장 0원 가계산은 같은 행을 완료하며 입금·0원 거래 기록을 생성하지 않는다")
    void zeroProvisionalDividendCompletesWithoutMoneyMovement() {
        long fixtureId = prepareDividendFixture(true, true, true);
        submitManualStats(fixtureId, 0, 6_500);
        eventIngestService.onFullTime(fixtureId);
        DividendPayout pending = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        assertEquals(0L, pending.getStatScoreMilli());
        assertEquals(0L, pending.getPerShareAmount());
        assertNull(pending.getSettledAt());
        clock.advance(GRACE_WINDOW);
        fixtureSettlementScheduler.tick();
        DividendPayout completed = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        assertEquals(pending.getId(), completed.getId());
        assertEquals(0L, completed.getPerShareAmount());
        assertEquals(clock.instant(), completed.getSettledAt());
        assertEquals(FixtureStatus.SETTLED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());
        fixtureSettlementService.settleFixture(fixtureId);
        assertEquals(0L, accountTransactionRepository.count());
    }

    @ParameterizedTest(name = "canceled={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("정산 대상 조회 뒤 보류·취소가 커밋되면 기존 대상 목록으로도 지급할 수 없다")
    void staleSettlementCandidateCannotPayHeldOrCanceledFixture(boolean canceled) {
        long fixtureId = prepareDividendFixture(true, true, true);
        eventIngestService.onFullTime(fixtureId);
        requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        clock.advance(GRACE_WINDOW);
        List<Long> candidates = fixtureSettlementService.findDueFixtureIds();
        assertTrue(candidates.contains(fixtureId));
        List<Map<String, Object>> before = payoutSnapshot(fixtureId);
        fixtureSettlementService.holdSettlement(fixtureId);
        if (canceled) {
            fixtureSettlementService.cancelSettlement(fixtureId);
            assertThrows(com.dfkef.footballstock.global.error.BusinessException.class,
                    () -> fixtureSettlementService.releaseSettlementHold(fixtureId));
            assertThrows(com.dfkef.footballstock.global.error.BusinessException.class,
                    () -> fixtureSettlementService.supplementPlayer(fixtureId, DIVIDEND_PLAYER_ID, MatchSide.HOME));
        }
        candidates.forEach(fixtureSettlementService::settleFixture);
        submitManualStats(fixtureId, 90, 6_600);
        if (canceled) {
            assertEquals(before, payoutSnapshot(fixtureId));
            assertEquals(FixtureStatus.SETTLEMENT_CANCELED,
                    fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
            assertStoredPreview(fixtureId, 1_000L, 100L, FixtureStatus.SETTLEMENT_CANCELED, null);
        } else {
            assertEquals(120L, requirePayout(fixtureId, DIVIDEND_PLAYER_ID).getPerShareAmount());
            assertEquals(FixtureStatus.SETTLEMENT_HELD,
                    fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
            fixtureSettlementService.releaseSettlementHold(fixtureId);
            fixtureSettlementScheduler.tick();
            assertEquals(2_200L, dividendWalletBalance());
            assertNotNull(requirePayout(fixtureId, DIVIDEND_PLAYER_ID).getSettledAt());
            assertThrows(com.dfkef.footballstock.global.error.BusinessException.class,
                    () -> fixtureSettlementService.cancelSettlement(fixtureId));
            return;
        }
        assertEquals(10L, entitlementRepository.findByFixtureIdAndPlayerId(
                fixtureId, DIVIDEND_PLAYER_ID).getFirst().getQuantityAtFt());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());
    }

    @Test
    @DisplayName("FT의 실제 수량·가계산 저장 뒤 실패하면 상태와 두 스냅샷을 함께 롤백하고 재시도한다")
    void fullTimeFailureRollsBackProvisionalEntitlementsAndFixtureState() {
        long fixtureId = prepareDividendFixture(true, true, true);
        var snapshotsWritten = new java.util.concurrent.atomic.AtomicBoolean();
        org.mockito.Mockito.doAnswer(invocation -> {
            // count 쿼리는 실제 JPA 쓰기를 flush하여 실패 직전 저장 여부를 확인한다.
            long entitlementRows = entitlementRepository.count();
            long payoutRows = payoutRepository.count();
            snapshotsWritten.set(entitlementRows == 1L && payoutRows == 1L);
            throw new IllegalStateException("FT failed after snapshot writes");
        }).when(notificationService).createNotification(org.mockito.ArgumentMatchers.any());
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> eventIngestService.onFullTime(fixtureId));
        assertEquals("FT failed after snapshot writes", failure.getMessage());
        assertEquals(FixtureStatus.LIVE, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertNull(fixtureRepository.findById(fixtureId).orElseThrow().getFinishedAt());
        assertEquals(0L, entitlementRepository.count());
        assertEquals(0L, payoutRepository.count());
        assertEquals(1_000L, dividendWalletBalance());
        assertEquals(0L, accountTransactionRepository.count());
        assertTrue(snapshotsWritten.get(), "오류 주입 전에 실제 수량과 가계산이 모두 저장되어야 합니다");

        org.mockito.Mockito.doNothing().when(notificationService).createNotification(org.mockito.ArgumentMatchers.any());
        eventIngestService.onFullTime(fixtureId);
        assertNull(requirePayout(fixtureId, DIVIDEND_PLAYER_ID).getSettledAt());
        assertEquals(1L, entitlementRepository.count());
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.never())
                .createNotification(org.mockito.ArgumentMatchers.argThat(
                        data -> data.type() == com.dfkef.footballstock.user.domain.NotificationType.DIVIDEND_PAID));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"MANUAL_FIRST", "SETTLEMENT_FIRST", "SETTLEMENT_TWICE"})
    @DisplayName("수기 정정·정산과 중복 정산은 경기 잠금으로 직렬화되어 완료 시각을 되돌리지 않고 한 번 지급한다")
    void manualCorrectionAndSettlementAreSerializedWithoutReopeningPayout(String order) throws Exception {
        long fixtureId = prepareDividendFixture(true, true, true);
        eventIngestService.onFullTime(fixtureId);
        long provisionalId = requirePayout(fixtureId, DIVIDEND_PLAYER_ID).getId();
        clock.advance(GRACE_WINDOW);
        var firstOwnsFixture = new java.util.concurrent.CountDownLatch(1);
        var secondAttemptsFixture = new java.util.concurrent.CountDownLatch(1);
        var secondLockReturned = new java.util.concurrent.CountDownLatch(1);
        var releaseFirst = new java.util.concurrent.CountDownLatch(1);
        // Spring Data 인터페이스 spy는 추상 메서드 callRealMethod 대신 기존 실제 저장소 위임을 사용한다.
        org.mockito.stubbing.Answer<?> repositoryDelegate = org.mockito.Mockito.mockingDetails(fixtureRepository)
                .getMockCreationSettings().getDefaultAnswer();
        org.mockito.Mockito.doAnswer(invocation -> {
            String actor = Thread.currentThread().getName();
            if ("dividend-first".equals(actor)) {
                Object lockedFixture = repositoryDelegate.answer(invocation);
                firstOwnsFixture.countDown();
                assertTrue(releaseFirst.await(10, java.util.concurrent.TimeUnit.SECONDS), "첫 경기 잠금 해제 신호");
                return lockedFixture;
            }
            if ("dividend-second".equals(actor)) {
                secondAttemptsFixture.countDown();
                Object lockedFixture = repositoryDelegate.answer(invocation);
                secondLockReturned.countDown();
                return lockedFixture;
            }
            return repositoryDelegate.answer(invocation);
        }).when(fixtureRepository).findWithLockById(fixtureId);
        Runnable settle = () -> fixtureSettlementService.settleFixture(fixtureId);
        Runnable correct = () -> submitManualStats(fixtureId, 90, 6_600);
        Runnable firstAction = "MANUAL_FIRST".equals(order) ? correct : settle;
        Runnable secondAction = "MANUAL_FIRST".equals(order) || "SETTLEMENT_TWICE".equals(order) ? settle : correct;
        var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit(() -> {
                Thread.currentThread().setName("dividend-first");
                firstAction.run();
            });
            boolean firstLockedFixture = firstOwnsFixture.await(10, java.util.concurrent.TimeUnit.SECONDS);
            if (!firstLockedFixture && first.isDone()) {
                // 잠금 신호 전 작업이 실패했으면 Future의 실제 원인을 숨기지 않는다.
                first.get(10, java.util.concurrent.TimeUnit.SECONDS);
            }
            assertTrue(firstLockedFixture,
                    "첫 작업은 스탯·배당을 읽기 전에 경기 잠금을 확보해야 합니다");
            var second = executor.submit(() -> {
                Thread.currentThread().setName("dividend-second");
                secondAction.run();
            });
            assertTrue(secondAttemptsFixture.await(10, java.util.concurrent.TimeUnit.SECONDS),
                    "두 번째 작업도 공통 경기 잠금을 거쳐야 합니다");
            assertFalse(secondLockReturned.await(1, java.util.concurrent.TimeUnit.SECONDS),
                    "첫 트랜잭션이 열린 동안 두 번째 실제 잠금 조회는 반환될 수 없습니다");
            releaseFirst.countDown();
            first.get(10, java.util.concurrent.TimeUnit.SECONDS);
            second.get(10, java.util.concurrent.TimeUnit.SECONDS);
        } finally {
            releaseFirst.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(10, java.util.concurrent.TimeUnit.SECONDS));
        }
        DividendPayout completed = requirePayout(fixtureId, DIVIDEND_PLAYER_ID);
        long expectedAmount = "MANUAL_FIRST".equals(order) ? 120L : 100L;
        assertEquals(provisionalId, completed.getId());
        assertEquals(expectedAmount * 10L, completed.getStatScoreMilli());
        assertEquals(expectedAmount, completed.getPerShareAmount());
        assertEquals(0L, secondLockReturned.getCount());
        assertEquals(clock.instant(), completed.getSettledAt());
        assertEquals(FixtureStatus.SETTLED, fixtureRepository.findById(fixtureId).orElseThrow().getStatus());
        assertEquals(1_000L + expectedAmount * 10L, dividendWalletBalance());
        assertEquals(2L, accountTransactionRepository.count());
        assertEquals(0L, jdbcTemplate.queryForObject("SELECT SUM(cash_delta) FROM account_transaction", Long.class));
        if (!"SETTLEMENT_TWICE".equals(order)) {
            assertEquals(6_600, playerMatchStatRepository.findByFixtureIdAndPlayerId(
                    fixtureId, DIVIDEND_PLAYER_ID).orElseThrow().getRatingMilli());
        }
        List<Map<String, Object>> completedSnapshot = payoutSnapshot(fixtureId);
        fixtureSettlementService.settleFixture(fixtureId);
        assertEquals(completedSnapshot, payoutSnapshot(fixtureId));
        assertEquals(1_000L + expectedAmount * 10L, dividendWalletBalance());
        assertEquals(2L, accountTransactionRepository.count());
    }

    private void assertStoredPreview(long fixtureId, Long score, Long amount,
                                     FixtureStatus status, Instant settledAt) {
        org.mockito.Mockito.clearInvocations(statScoreCalculator);
        List<Map<String, Object>> before = payoutSnapshot(fixtureId);
        long cashBefore = dividendWalletBalance();
        long recordsBefore = accountTransactionRepository.count();
        for (int read = 0; read < 2; read++) {
            var preview = dividendService.getFixtureDividends(fixtureId).getFirst();
            assertEquals(DIVIDEND_PLAYER_ID, preview.playerId());
            assertEquals(score, preview.statScoreMilli());
            assertEquals(amount, preview.perShareAmountUnit());
            assertEquals(status, preview.fixtureStatus());
            assertEquals(settledAt, preview.settledAt());
        }
        org.mockito.Mockito.verify(statScoreCalculator, org.mockito.Mockito.never())
                .calculateMilli(org.mockito.ArgumentMatchers.any());
        assertEquals(before, payoutSnapshot(fixtureId));
        assertEquals(cashBefore, dividendWalletBalance());
        assertEquals(recordsBefore, accountTransactionRepository.count());
    }

    private long prepareDividendFixture(boolean statsAvailable, boolean oddsAvailable, boolean holderAtFt) {
        insertDividendPlayer(DIVIDEND_PLAYER_ID, 50L, 100L);
        jdbcTemplate.update("""
                INSERT INTO member(id,email,password_hash,nickname,role,created_at)
                VALUES (?,'dividend-qa@test.local','hash','dividend-qa','USER',?)
                """, DIVIDEND_MEMBER_ID, Timestamp.from(BASE_TIME));
        jdbcTemplate.update("INSERT INTO wallet(member_id,balance,locked_balance,version) VALUES (?,1000,0,0)",
                DIVIDEND_MEMBER_ID);
        if (holderAtFt) {
            jdbcTemplate.update("""
                    INSERT INTO holding(member_id,player_id,quantity,locked_quantity,total_cost,version)
                    VALUES (?,?,7,3,0,0)
                    """, DIVIDEND_MEMBER_ID, DIVIDEND_PLAYER_ID);
        }
        Fixture fixture = Fixture.builder().provider("MANUAL").externalFixtureId("dividend-qa")
                .competition("Premier League").homeTeam("Home").awayTeam("Away")
                .homeExternalTeamId(50L).awayExternalTeamId(42L)
                .kickoffAt(BASE_TIME.minusSeconds(5_400)).status(FixtureStatus.LIVE).build();
        if (oddsAvailable) {
            fixture.snapshotOdds(3_000L, 3_000L, 3_000L, 1_000L, 1_000L,
                    "MANUAL", BASE_TIME.minusSeconds(5_401));
        }
        fixtureRepository.saveAndFlush(fixture);
        long fixtureId = fixture.getId();
        fixtureRosterService.register(fixtureId,
                List.of(new RosterEntry(DIVIDEND_PLAYER_ID, 50L, MatchSide.HOME)));
        if (statsAvailable) {
            submitManualStats(fixtureId, 90, 6_500);
        }
        return fixtureId;
    }

    private void submitManualStats(long fixtureId, int minutes, int ratingMilli) {
        manualMatchStatProvider.submitStats(fixtureId, new ManualStatSnapshot(
                "qa|" + fixtureId + "|" + minutes + "|" + ratingMilli,
                List.of(new StatLine(DIVIDEND_PLAYER_ID, 50L,
                        minutes, 0, 0, ratingMilli, 0, MatchSide.HOME))));
    }

    private long dividendWalletBalance() {
        return jdbcTemplate.queryForObject("SELECT balance+locked_balance FROM wallet WHERE member_id=?",
                Long.class, DIVIDEND_MEMBER_ID);
    }

    private void insertDividendPlayer(long playerId, long externalTeamId, long dividendUnit) {
        jdbcTemplate.update("""
                INSERT INTO player(id,external_player_id,external_team_id,name,team,position,market_value_eur_k,
                    listing_price,total_shares,es0_baseline_milli,dividend_unit,bot_intensity,status,listed_at)
                VALUES (?,?,?,?,'team','FW',100000,6000,100,10000,?,'OFF','LISTED',?)
                """, playerId, playerId, externalTeamId, "dividend-player-" + playerId, dividendUnit,
                Timestamp.from(BASE_TIME.minusSeconds(86_400)));
    }

    private DividendPayout requirePayout(long fixtureId, long playerId) {
        return payoutRepository.findByFixtureIdAndPlayerId(fixtureId, playerId)
                .orElseThrow(() -> new AssertionError("FT 가계산 행이 없습니다: fixtureId="
                        + fixtureId + ", playerId=" + playerId));
    }

    private List<Map<String, Object>> payoutSnapshot(long fixtureId) {
        return jdbcTemplate.queryForList("""
                SELECT id, player_id, stat_score_milli, per_share_amount, settled_at
                FROM dividend_payout WHERE fixture_id=? ORDER BY player_id
                """, fixtureId);
    }

    /** 재생을 목표 경기 분까지 진행시켜 그 시점까지의 평점·이벤트 큐를 비운다. */
    private void replayToMatchMinute(Instant replayStartedAt, long matchMinute) {
        Instant target = replayStartedAt.plusSeconds(matchMinute * SECONDS_PER_MATCH_MINUTE);
        if (target.isAfter(clock.instant())) {
            clock.moveTo(target);
        }
        replayProvider.tick();
    }

    /** 반응 지연과 지터가 지난 뒤 봇을 한 바퀴 순회시킨다. */
    private void letBotsReact() {
        clock.advance(REACTION_WINDOW);
        botEngine.tick();
    }

    private PlayerMatchEvent storedEvent(String externalEventId) {
        return eventRepository.findByProviderAndExternalEventId("REPLAY", externalEventId).orElseThrow();
    }

    /** 테스트 리소스의 리플레이 JSON을 관리자 업로드와 같은 multipart 파일로 만든다. */
    private MockMultipartFile replayFixtureUpload() {
        try (InputStream inputStream = new ClassPathResource("replay/" + FIXTURE_FILE).getInputStream()) {
            return new MockMultipartFile(
                    "fixtureFile", FIXTURE_FILE, MediaType.APPLICATION_JSON_VALUE, inputStream);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** 상장 시 만든 시장조성 봇의 회원 ID. */
    private long marketMakerId(List<BotConfig> activeBotList) {
        return activeBotList.stream()
                .filter(botConfig -> botConfig.getStrategy() == BotStrategyType.MM)
                .findFirst()
                .orElseThrow()
                .getBotId();
    }

    private long holdingQuantity(long memberId, long playerId) {
        return holdingRepository.findById(new HoldingId(memberId, playerId))
                .map(Holding::getQuantity)
                .orElse(0L);
    }

    /**
     * 배당 대상자의 <b>총 현금</b>을 회원별로 읽는다.
     * <p>
     * 주문 예약은 {@code balance}에서 {@code lockedBalance}로 옮길 뿐 총액을 바꾸지 않는다.
     * 배당이 실제로 들어왔는지 보려면 두 칸을 합친 값을 비교해야 예약 이동에 흔들리지 않는다.
     */
    private Map<Long, Long> walletCashMap(List<DividendEntitlement> entitlementList) {
        List<Long> memberIdList = entitlementList.stream()
                .map(entitlement -> entitlement.getMember().getId())
                .toList();

        return walletRepository.findAllById(memberIdList).stream()
                .collect(Collectors.toMap(
                        Wallet::getMemberId,
                        wallet -> wallet.getBalance() + wallet.getLockedBalance()));
    }

    private void insertMarketConfigSeed() {
        insertMarketConfig("total_shares_value", Long.toString(TOTAL_SHARES));
        insertMarketConfig("fee_rate_bp", "25");
        insertMarketConfig("settlement_grace_minutes", "1440");
        insertMarketConfig("bot_low_tick_divisor", "2");
        insertMarketConfig("bot_low_quantity_percent", "50");
        insertMarketConfig("DOMESTIC_LEAGUE", "1000");
    }

    /**
     * 상장이 읽는 대회 분류와 리그 강도 묶음을 결과만 심어 둔다.
     * <p>
     * 대회 수집(HTTP)과 Opta CSV 적재는 2단계 통합 테스트가 이미 검증한다 —
     * 이 테스트가 보려는 것은 상장부터 배당까지 이어지는 흐름이다.
     */
    private void insertCompetitionCatalog() {
        jdbcTemplate.update(
                """
                INSERT INTO competition (api_football_league_id, country_name, name, listing_supported, fixture_supported)
                VALUES (?, 'England', 'Premier League', TRUE, TRUE)
                """,
                LEAGUE_ID
        );
        jdbcTemplate.update(
                """
                INSERT INTO competition_classification (api_football_league_id, competition_type)
                VALUES (?, 'DOMESTIC_LEAGUE')
                """,
                LEAGUE_ID
        );
        jdbcTemplate.update(
                """
                INSERT INTO league_strength_snapshot
                    (source, league_id, source_as_of_date, league_rank,
                     raw_source_score_milli, strength_multiplier_milli, fetched_at)
                VALUES ('OPTA', ?, ?, 1, 92000, 1000, ?)
                """,
                LEAGUE_ID,
                java.sql.Date.valueOf(STRENGTH_DATE),
                Timestamp.from(BASE_TIME)
        );
    }

    private void insertMarketConfig(String key, String value) {
        jdbcTemplate.update(
                "INSERT INTO market_config (config_key, config_value) VALUES (?, ?)",
                key,
                value
        );
    }

    private void clearDatabase() {
        // 거래 기록은 DELETE가 트리거로 막혀 있어 (D24 append-only) DDL로 비운다.
        jdbcTemplate.execute("TRUNCATE TABLE account_transaction");

        List.of(
                "dividend_entitlement",
                "dividend_payout",
                "value_trading_cycle_order",
                "value_trading_cycle",
                "value_bot_state",
                "bot_order_signal",
                "bot_input_observation",
                "panic_bot_state",
                "momentum_bot_state",
                "mm_ladder_state",
                "bot_config",
                "trade",
                "orders",
                "holding",
                "wallet",
                "es0_season_competition",
                "es0_season_input",
                "player_match_stat",
                "fixture_listed_player",
                "player_match_event",
                "fixture",
                "player",
                "team",
                "league_strength_snapshot",
                "competition_classification",
                "competition",
                "member",
                "market_config",
                "replay_fixture_file"
        ).forEach(table -> {
            if ("player_match_event".equals(table)) {
                // 정정 이벤트의 자기참조 FK를 지켜, 후속 이벤트부터 원본 방향으로 지운다.
                int removed;
                do {
                    removed = jdbcTemplate.update("""
                            DELETE current_event FROM player_match_event AS current_event
                            LEFT JOIN player_match_event AS successor
                                ON successor.supersedes_event_id=current_event.id
                            WHERE successor.id IS NULL
                            """);
                } while (removed > 0);
            } else {
                jdbcTemplate.execute("DELETE FROM " + table);
            }
        });
    }

    /** 테스트가 직접 미는 시계 — 재생 경과 시간과 정정 유예를 초 단위로 재현한다 (D31). */
    static final class MutableClock extends Clock {

        private final ZoneId zone;
        private volatile Instant instant;

        private MutableClock(Instant instant, ZoneId zone) {
            this.instant = instant;
            this.zone = zone;
        }

        void advance(Duration amount) {
            instant = instant.plus(amount);
        }

        void moveTo(Instant target) {
            instant = target;
        }

        @Override
        public ZoneId getZone() {
            return zone;
        }

        @Override
        public Clock withZone(ZoneId targetZone) {
            return new MutableClock(instant, targetZone);
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockAndProviderConfig {

        /**
         * {@code @Scheduled} 자동 실행을 끈다.
         * <p>
         * 이 슬라이스도 {@code FootballstockApplication}을 설정 클래스로 잡기 때문에 거기 붙은
         * {@code @EnableScheduling}이 그대로 살아난다. 그러면 {@code BotEngine}·{@code ReplayProvider}가
         * 테스트가 부르지 않은 틱을 백그라운드에서 돌려 취소·재주문이 끼어든다 —
         * 재생은 결정론이어야 하므로 (D31) 틱은 테스트만 직접 호출한다.
         */
        @Bean
        static BeanFactoryPostProcessor disableScheduledTicks() {
            return beanFactory -> {
                if (beanFactory instanceof BeanDefinitionRegistry registry
                        && registry.containsBeanDefinition(
                                SCHEDULED_PROCESSOR_BEAN_NAME)) {
                    registry.removeBeanDefinition(
                            SCHEDULED_PROCESSOR_BEAN_NAME);
                }
            };
        }

        @Bean
        MutableClock clock() {
            return new MutableClock(BASE_TIME, ZoneOffset.UTC);
        }

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @Bean
        SimpMessagingTemplate messagingTemplate() {
            return mock(SimpMessagingTemplate.class);
        }

        @Bean
        com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider apiFootballFixtureProvider() {
            return mock(com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider.class);
        }

        @Bean
        APIbasedSyncService apiBasedSyncService() {
            return mock(APIbasedSyncService.class);
        }

        @Bean
        PlayerSeasonStatsProvider playerSeasonStatsProvider() {
            return new PlayerSeasonStatsProvider() {
                @Override
                public String providerKey() {
                    return "API_FOOTBALL";
                }

                @Override
                public List<Integer> fetchSeasons(long externalPlayerId) {
                    requireExpectedPlayer(externalPlayerId);
                    return List.of(2023, 2024);
                }

                @Override
                public List<SeasonCompetitionStats> fetchSeasonStats(
                        long externalPlayerId,
                        int season
                ) {
                    requireExpectedPlayer(externalPlayerId);
                    requireExpectedSeason(season);
                    return List.of(new SeasonCompetitionStats(
                            TEAM_ID, LEAGUE_ID, 38, 38, 38, 0, 7_000, 0, 3_420));
                }
            };
        }

        @Bean
        ListingDataProvider listingDataProvider() {
            return new ListingDataProvider() {
                @Override
                public String providerKey() {
                    return "API_FOOTBALL";
                }

                @Override
                public PlayerListingInfo fetchPlayerListingInfo(long externalPlayerId) {
                    requireExpectedPlayer(externalPlayerId);
                    return new PlayerListingInfo(
                            EXTERNAL_PLAYER_ID,
                            "Erling Haaland",
                            "https://media.api-sports.io/football/players/276.png",
                            "Manchester City",
                            "FW",
                            TEAM_ID,
                            null
                    );
                }

                @Override
                public TeamInfo fetchTeam(long apiFootballTeamId) {
                    requireExpectedTeam(apiFootballTeamId);
                    return new TeamInfo(TEAM_ID, "Manchester City", false);
                }

                @Override
                public List<TransferRecord> fetchTransfers(long apiFootballPlayerId) {
                    requireExpectedPlayer(apiFootballPlayerId);
                    return List.of();
                }

                @Override
                public List<TeamSeasonFixture> fetchTeamSeasonFixtures(
                        long apiFootballTeamId,
                        int seasonYear
                ) {
                    requireExpectedTeam(apiFootballTeamId);
                    requireExpectedSeason(seasonYear);

                    LocalDate firstKickoff = LocalDate.of(seasonYear, 8, 1);
                    return IntStream.range(0, 38)
                            .mapToObj(index -> new TeamSeasonFixture(
                                    seasonYear * 10_000L + index,
                                    firstKickoff.plusDays(index),
                                    LEAGUE_ID,
                                    "FT"
                            ))
                            .toList();
                }

                @Override
                public List<CompetitionCalendar> fetchSeasonCalendar(int seasonYear) {
                    requireExpectedSeason(seasonYear);
                    return List.of(new CompetitionCalendar(
                            LEAGUE_ID,
                            LocalDate.of(seasonYear, 8, 1),
                            LocalDate.of(seasonYear + 1, 5, 31)
                    ));
                }
            };
        }

        private static void requireExpectedPlayer(long externalPlayerId) {
            if (externalPlayerId != EXTERNAL_PLAYER_ID) {
                throw new IllegalArgumentException("unexpected externalPlayerId=" + externalPlayerId);
            }
        }

        private static void requireExpectedTeam(long apiFootballTeamId) {
            if (apiFootballTeamId != TEAM_ID) {
                throw new IllegalArgumentException("unexpected teamId=" + apiFootballTeamId);
            }
        }

        private static void requireExpectedSeason(int season) {
            if (season != 2023 && season != 2024) {
                throw new IllegalArgumentException("unexpected season=" + season);
            }
        }
    }
}
