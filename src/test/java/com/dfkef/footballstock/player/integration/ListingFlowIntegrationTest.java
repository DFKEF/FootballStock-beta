package com.dfkef.footballstock.player.integration;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.bot.service.MarketMakerOrderManager;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.bot.strategy.MarketMakerOrderPlanCalculator;
import com.dfkef.footballstock.bot.strategy.ValueForecastCalculator;
import com.dfkef.footballstock.market.service.OrderExecutor;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.service.NotificationService;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.json.JsonMapper;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import static com.dfkef.footballstock.economy.domain.AccountType.BONUS_POOL;
import static com.dfkef.footballstock.economy.domain.AccountType.LIQUIDITY_POOL;
import static com.dfkef.footballstock.economy.domain.AccountType.SHARE_ISSUER;
import static com.dfkef.footballstock.economy.domain.AccountType.TREASURY;
import static com.dfkef.footballstock.economy.domain.AccountType.USER;
import static com.dfkef.footballstock.economy.domain.TransactionReason.BOT_FUNDING;
import static com.dfkef.footballstock.economy.domain.TransactionReason.BOT_IPO_ALLOC;
import static com.dfkef.footballstock.economy.domain.TransactionReason.IPO_ALLOC;
import static com.dfkef.footballstock.economy.domain.TransactionReason.MM_FUNDING;
import static com.dfkef.footballstock.economy.domain.TransactionReason.SEED;
import static com.dfkef.footballstock.economy.domain.TransactionReason.SHARE_ISSUE;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.service.BotSetupService;
import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.service.TransactionReplayVerifier;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.HoldingId;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.market.service.MatchingEngine;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.service.OrderValidator;
import com.dfkef.footballstock.market.service.TradeSettler;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.Es0SeasonInputSnapshot;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.provider.ListingDataProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.Es0SeasonInputSnapshotRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync;
import com.dfkef.footballstock.player.service.Es0Calculator;
import com.dfkef.footballstock.player.service.HistoricalScoreNormalizer;
import com.dfkef.footballstock.player.service.LeagueStrengthCalculator;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.LeagueCatalogImporter;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.ObjectMapper;

@ActiveProfiles("test")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        ListingFlowIntegrationTest.TestClockAndHttpConfig.class,
        MarketConfigService.class,
        AccountTransactionService.class,
        TransactionReplayVerifier.class,
        CompetitionCatalogSync.class,
        LeagueStrengthCalculator.class,
        LeagueCatalogImporter.class,
        StatScoreCalculator.class,
        HistoricalScoreNormalizer.class,
        Es0Calculator.class,
        BotSetupService.class,
        MarketMakerOrderPlanCalculator.class,
        ValueForecastCalculator.class,
        BotContextFactory.class,
        BotInputLifecycle.class,
        BotExpectationCalculator.class,
        MarketMakerStrategy.class,
        MarketMakerOrderManager.class,
        OrderExecutor.class,
        ListingService.class,
        OrderValidator.class,
        TradeSettler.class,
        MatchingEngine.class,
        OrderService.class,
        com.dfkef.footballstock.bot.service.BotOrderService.class,
        com.dfkef.footballstock.bot.service.BotDecisionService.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
class ListingFlowIntegrationTest {

    @MockitoBean
    private NotificationService notificationService;

    private static final long EXTERNAL_PLAYER_ID = 276L;
    private static final long LEAGUE_ID = 39L;
    private static final long TEAM_ID = 50L;
    private static final long BUYER_ID = 1_001L;
    private static final long TOTAL_SHARES = 10_000L;
    private static final long BUYER_INITIAL_BALANCE = 100_000_000L;
    private static final Instant BASE_TIME = Instant.parse("2026-08-02T00:00:00Z");
    private static final LocalDate STRENGTH_DATE = LocalDate.parse("2026-08-02");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private LeagueCatalogImporter leagueCatalogImporter;

    @Autowired
    private ListingService listingService;

    @Autowired
    private PlayerSeasonStatsProvider playerSeasonStatsProvider;

    @Autowired
    private ListingDataProvider listingDataProvider;

    @Autowired
    private OrderService orderService;

    @Autowired
    private TransactionReplayVerifier replayVerifier;

    @Autowired
    private AccountTransactionService accountTransactionService;

    @Autowired
    private CompetitionRepository competitionRepository;

    @Autowired
    private CompetitionClassificationRepository classificationRepository;

    @Autowired
    private LeagueStrengthSnapshotRepository strengthSnapshotRepository;

    @Autowired
    private TeamRepository teamRepository;

    @Autowired
    private PlayerRepository playerRepository;

    @Autowired
    private Es0SeasonInputSnapshotRepository seasonInputRepository;

    @Autowired
    private AccountTransactionRepository accountTransactionRepository;

    @Autowired
    private MemberRepository memberRepository;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private BotConfigRepository botConfigRepository;

    @Autowired
    private HoldingRepository holdingRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private TradeRepository tradeRepository;

    @Autowired
    private MockRestServiceServer server;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        server.reset();
        clearDatabase();
        insertMarketConfig("total_shares_value", Long.toString(TOTAL_SHARES));
        insertMarketConfig(CompetitionType.DOMESTIC_LEAGUE.name(), "1000");
        insertMarketConfig(CompetitionType.CONMEBOL_LIBERTADORES.name(), "950");
        insertMarketConfig(CompetitionType.AFC_CHAMPIONS_LEAGUE.name(), "850");
        insertMarketConfig(CompetitionType.CAF_CHAMPIONS_LEAGUE.name(), "800");
        insertMarketConfig(CompetitionType.CONCACAF_CHAMPIONS_CUP.name(), "800");
        insertMarketConfig(CompetitionType.OFC_CHAMPIONS_LEAGUE.name(), "450");
        insertMarketConfig("fee_rate_bp", "25");
    }

    @AfterEach
    void verifyExternalRequests() {
        server.verify();
    }

    @Test
    @DisplayName("3단계: 실제 MySQL에서 수집·강도 스냅샷·상장·발행 거래 기록을 하나의 흐름으로 저장한다")
    void persistsCurrentStageThreeListingFlow(@TempDir Path tempDir) throws IOException {
        long playerId = listPlayerThroughStageThree(tempDir);

        assertCurrentStageThreeState(playerId);
    }

    @Test
    void duplicateListingDoesNotFundBotsTwice(@TempDir Path tempDir) throws IOException {
        long playerId = listPlayerThroughStageThree(tempDir);
        long cashBefore = jdbcTemplate.queryForObject("SELECT SUM(balance) FROM wallet", Long.class);
        long holdingsBefore = jdbcTemplate.queryForObject("SELECT SUM(quantity) FROM holding", Long.class);
        long treasuryBefore = accountTransactionService.getTreasuryShares(playerId);
        BusinessException failure = assertThrows(BusinessException.class, () -> listingService.listPlayer(new ListingRequest(
                EXTERNAL_PLAYER_ID, "Erling Haaland", "https://media.api-sports.io/football/players/276.png",
                "Manchester City", "FW", 50_000), playerSeasonStatsProvider, listingDataProvider));

        assertEquals(ErrorCode.DUPLICATE_LISTING, failure.getErrorCode());
        assertEquals(cashBefore, jdbcTemplate.queryForObject("SELECT SUM(balance) FROM wallet", Long.class));
        assertEquals(holdingsBefore, jdbcTemplate.queryForObject("SELECT SUM(quantity) FROM holding", Long.class));
        assertEquals(treasuryBefore, accountTransactionService.getTreasuryShares(playerId));
        assertEquals(41L, botConfigRepository.count());
        assertEquals(88L, accountTransactionRepository.count());
        assertEquals(1L, playerRepository.count());
    }

    @Test
    void failedFinalFundingRollsBackEntireListing(@TempDir Path tempDir) throws IOException {
        jdbcTemplate.execute("""
                CREATE TRIGGER test_reject_bot_funding BEFORE INSERT ON account_transaction
                FOR EACH ROW BEGIN
                    IF NEW.reason = 'BOT_FUNDING' THEN
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'test funding failure';
                    END IF;
                END
                """);
        try {
            assertThrows(RuntimeException.class, () -> listPlayerThroughStageThree(tempDir));
            assertEquals(0L, playerRepository.count());
            assertEquals(0L, botConfigRepository.count());
            assertEquals(0L, walletRepository.count());
            assertEquals(0L, holdingRepository.count());
            assertEquals(0L, accountTransactionRepository.count());
            assertEquals(0, memberRepository.findByRole(Role.BOT).size());
            assertEquals(0L, seasonInputRepository.count());
            assertEquals(0L, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM es0_season_competition", Long.class));
            assertEquals(0L, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM mm_ladder_state", Long.class));
        } finally {
            jdbcTemplate.execute("DROP TRIGGER test_reject_bot_funding");
        }
    }

    @Test
    @DisplayName("3→4단계: 상장 서비스가 만든 종목을 주문 서비스가 그대로 체결하고 전체 거래 기록을 재생한다")
    void tradesPlayerCreatedByStageThree(@TempDir Path tempDir) throws IOException {
        long playerId = listPlayerThroughStageThree(tempDir);
        Player listedPlayer = assertCurrentStageThreeState(playerId);

        Member marketMaker = prepareTradingParticipants(listedPlayer);
        long marketMakerId = marketMaker.getId();
        long marketMakerInitialShares = listedPlayer.getTotalShares() * 30L / 100L / 2L;
        long firstAskPrice = listedPlayer.getListingPrice()
                + Math.max(1L, listedPlayer.getListingPrice() * 60L / 10_000L);
        assertReplayIsConsistent();

        // 사용자 주문 접수 이벤트가 상장 때 저장한 MM 가격표의 지속 호가를 만든다.
        OrderResponse buyResponse = orderService.placeOrder(
                BUYER_ID,
                new OrderRequest(playerId, OrderSide.BUY, firstAskPrice + 1L, 4L)
        );

        Trade trade = tradeRepository.findAll().getFirst();
        Order sellOrder = orderRepository.findById(trade.getSellOrderId()).orElseThrow();
        Order buyOrder = orderRepository.findById(buyResponse.orderId()).orElseThrow();
        Holding buyerHolding = holdingRepository.findById(
                new HoldingId(BUYER_ID, playerId)
        ).orElseThrow();
        Holding marketMakerHolding = holdingRepository.findById(
                new HoldingId(marketMakerId, playerId)
        ).orElseThrow();

        assertAll(
                () -> assertEquals(1L, tradeRepository.count()),
                () -> assertEquals(playerId, trade.getPlayerId()),
                () -> assertEquals(marketMakerId, trade.getSellerId()),
                () -> assertEquals(BUYER_ID, trade.getBuyerId()),
                () -> assertEquals(firstAskPrice, trade.getPrice()),
                () -> assertEquals(4L, trade.getQuantity()),
                () -> assertEquals(OrderStatus.PARTIALLY_FILLED, sellOrder.getStatus()),
                () -> assertEquals(30L, sellOrder.getQuantity()),
                () -> assertEquals(26L, sellOrder.getRemainingQuantity()),
                () -> assertEquals(OrderStatus.FILLED, buyOrder.getStatus()),
                () -> assertEquals(4L, buyerHolding.getQuantity()),
                () -> assertEquals(marketMakerInitialShares - 4L,
                        marketMakerHolding.getQuantity() + marketMakerHolding.getLockedQuantity()),
                () -> assertEquals(4L, jdbcTemplate.queryForObject(
                        "SELECT net_sold_quantity FROM mm_ladder_state WHERE player_id = ?",
                        Long.class, playerId))
        );

        List<AccountTransaction> settlementRows = accountTransactionRepository.findAll().stream()
                .filter(row -> Objects.equals(trade.getId(), row.getRefId()))
                .toList();
        assertAll(
                () -> assertEquals(5, settlementRows.size()),
                () -> assertEquals(1L,
                        settlementRows.stream().map(AccountTransaction::getGroupId).distinct().count()),
                () -> assertEquals(0L,
                        settlementRows.stream().mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(0L,
                        settlementRows.stream().mapToLong(AccountTransaction::getShareDelta).sum())
        );
        assertReplayIsConsistent();
    }

    @Test
    void panicBotSellsInitialSharesIntoMarketMakerBid(@TempDir Path tempDir) throws IOException {
        Player player = playerRepository.findById(listPlayerThroughStageThree(tempDir)).orElseThrow();
        BotConfig marketMaker = activeBot(BotStrategyType.MM);
        BotConfig panic = activeBot(BotStrategyType.PANIC);
        OrderIntent bid = new MarketMakerStrategy().evaluate(botContext(marketMaker, player, List.of())).newOrders().stream()
                .filter(intent -> intent.side() == OrderSide.BUY).findFirst().orElseThrow();
        assertTrue(orderService.placePostOnlyOrder(marketMaker.getBotId(), orderRequest(bid)).isPresent());

        BotVisibleEvent injury = new BotVisibleEvent(1L, EventType.INJURY,
                EXTERNAL_PLAYER_ID, TEAM_ID, null, null);
        OrderIntent sell = new PanicStrategy().evaluate(botContext(panic, player, List.of(injury))).newOrders().stream()
                .filter(intent -> intent.side() == OrderSide.SELL).findFirst().orElseThrow();
        orderService.placeOrder(panic.getBotId(), orderRequest(sell));

        Trade trade = tradeRepository.findAll().getFirst();
        assertEquals(marketMaker.getBotId(), trade.getBuyerId());
        assertEquals(panic.getBotId(), trade.getSellerId());
        assertTrue(trade.getQuantity() > 0L);
        assertReplayIsConsistent();
    }

    @Test
    void panicBotBuysWithInitialCashFromMarketMakerAsk(@TempDir Path tempDir) throws IOException {
        Player player = playerRepository.findById(listPlayerThroughStageThree(tempDir)).orElseThrow();
        BotConfig marketMaker = activeBot(BotStrategyType.MM);
        BotConfig panic = activeBot(BotStrategyType.PANIC);
        OrderIntent ask = new MarketMakerStrategy().evaluate(botContext(marketMaker, player, List.of())).newOrders().stream()
                .filter(intent -> intent.side() == OrderSide.SELL).findFirst().orElseThrow();
        assertTrue(orderService.placePostOnlyOrder(marketMaker.getBotId(), orderRequest(ask)).isPresent());

        BotVisibleEvent goal = new BotVisibleEvent(1L, EventType.GOAL,
                EXTERNAL_PLAYER_ID, TEAM_ID, null, null);
        OrderIntent buy = new PanicStrategy().evaluate(botContext(panic, player, List.of(goal))).newOrders().stream()
                .filter(intent -> intent.side() == OrderSide.BUY).findFirst().orElseThrow();
        orderService.placeOrder(panic.getBotId(), orderRequest(buy));

        Trade trade = tradeRepository.findAll().getFirst();
        assertEquals(panic.getBotId(), trade.getBuyerId());
        assertEquals(marketMaker.getBotId(), trade.getSellerId());
        assertTrue(trade.getQuantity() > 0L);
        assertReplayIsConsistent();
    }

    private BotConfig activeBot(BotStrategyType strategy) {
        return botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE).stream()
                .filter(config -> config.getStrategy() == strategy).findFirst().orElseThrow();
    }

    private BotContext botContext(BotConfig config, Player player, List<BotVisibleEvent> events) {
        long botId = config.getBotId();
        Wallet wallet = walletRepository.findById(botId).orElseThrow();
        Holding holding = holdingRepository.findById(new HoldingId(botId, player.getId())).orElseThrow();
        return new BotContext(botId, player.getId(), player.getListingPrice(),
                List.of(player.getListingPrice()), player.getListingPrice(), null,
                wallet.getBalance(), holding.getQuantity(), 25,
                new ObjectMapper().readTree(config.getParams()), EXTERNAL_PLAYER_ID, TEAM_ID,
                null, 0, 0, events, null, null);
    }

    private OrderRequest orderRequest(OrderIntent intent) {
        return new OrderRequest(intent.playerId(), intent.side(), intent.price(), intent.quantity());
    }

    private long listPlayerThroughStageThree(Path tempDir) throws IOException {
        Path optaCsv = tempDir.resolve("opta-ranking-support.csv");
        Files.writeString(optaCsv, """
                api_football_league_id,opta_rank,country,league_name,opta_overall_rating,players_statistics,fixtures_players_statistics
                39,1,England,Premier League,92.000,TRUE,TRUE
                """);
        assertEquals(1, leagueCatalogImporter.importCatalog(optaCsv).strengthRows());

        return listingService.listPlayer(new ListingRequest(
                EXTERNAL_PLAYER_ID,
                "Erling Haaland",
                "https://media.api-sports.io/football/players/276.png",
                "Manchester City",
                "FW",
                50_000
        ), playerSeasonStatsProvider, listingDataProvider).playerId();
    }

    private Player assertCurrentStageThreeState(long playerId) {
        Player player = playerRepository.findById(playerId).orElseThrow();
        Team team = teamRepository.findById(TEAM_ID).orElseThrow();
        LeagueStrengthSnapshot strength = strengthSnapshotRepository
                .findBySourceAndSourceAsOfDateAndLeagueId("OPTA", STRENGTH_DATE, LEAGUE_ID)
                .orElseThrow();
        List<Es0SeasonInputSnapshot> inputs = seasonInputRepository.findAll().stream()
                .sorted(Comparator.comparingInt(Es0SeasonInputSnapshot::getSeasonYear))
                .toList();
        List<AccountTransaction> transactionRows = accountTransactionRepository.findAll();
        List<AccountTransaction> issueRows = transactionRows.stream()
                .filter(row -> row.getReason() == SHARE_ISSUE)
                .toList();
        List<BotConfig> botConfigs = botConfigRepository
                .findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE);
        List<Member> botMembers = memberRepository.findByRole(Role.BOT);
        Map<Long, Long> walletBalanceByMemberId = walletRepository.findAllById(
                        botMembers.stream().map(Member::getId).toList()
                ).stream()
                .collect(Collectors.toMap(Wallet::getMemberId, Wallet::getBalance));
        Map<Long, Holding> holdingByMemberId = holdingRepository.findAll().stream()
                .filter(holding -> holding.getPlayerId().equals(playerId))
                .collect(Collectors.toMap(Holding::getMemberId, holding -> holding));
        BotConfig marketMakerConfig = botConfigs.stream()
                .filter(botConfig -> botConfig.getStrategy() == BotStrategyType.MM)
                .findFirst()
                .orElseThrow();
        long marketMakerId = marketMakerConfig.getBotId();
        Holding marketMakerHolding = holdingRepository.findById(
                new HoldingId(marketMakerId, playerId)
        ).orElseThrow();
        long marketMakerMaxShares = player.getTotalShares() * 30L / 100L;
        long marketMakerShares = marketMakerMaxShares / 2L;
        long marketMakerFunding = (10L + marketMakerMaxShares - marketMakerShares)
                * player.getListingPrice() * Money.UNIT_PER_PT;
        long directionalFunding = player.getListingPrice() * 8_200L * Money.UNIT_PER_PT;
        long listingPriceUnit = player.getListingPrice() * Money.UNIT_PER_PT;
        long directionalShares = holdingByMemberId.entrySet().stream()
                .filter(entry -> entry.getKey() != marketMakerId)
                .mapToLong(entry -> entry.getValue().getQuantity()).sum();
        long directionalCash = walletBalanceByMemberId.entrySet().stream()
                .filter(entry -> entry.getKey() != marketMakerId)
                .mapToLong(Map.Entry::getValue).sum();

        assertAll(
                () -> assertEquals(1L, competitionRepository.count()),
                () -> assertEquals("Manchester City", team.getName()),
                () -> assertFalse(team.isNational()),
                () -> assertEquals(1_000L, strength.getStrengthMultiplierMilli()),
                () -> assertEquals(EXTERNAL_PLAYER_ID, player.getExternalPlayerId()),
                () -> assertEquals("Erling Haaland", player.getName()),
                () -> assertEquals(5_000L, player.getListingPrice()),
                () -> assertEquals(TOTAL_SHARES, player.getTotalShares()),
                () -> assertEquals(10_000L, player.getEs0BaselineMilli()),
                () -> assertEquals(1_000_000L, player.getParticipationBaselinePpm()),
                () -> assertEquals(1_000L, player.getDividendUnit()),
                () -> assertEquals(BotIntensity.HIGH, player.getBotIntensity()),
                () -> assertEquals(PlayerStatus.LISTED, player.getStatus()),
                () -> assertEquals(BASE_TIME, player.getListedAt())
        );

        assertEquals(2, inputs.size());
        assertSeasonInput(inputs.get(0), 2023);
        assertSeasonInput(inputs.get(1), 2024);
        assertEquals(List.of(2023, 2024), jdbcTemplate.queryForList(
                "SELECT season_year FROM es0_season_competition WHERE player_id = ? AND league_id = ? ORDER BY season_year",
                Integer.class, playerId, LEAGUE_ID));

        AccountTransaction issuer = issueRows.stream()
                .filter(row -> row.getAccountType() == SHARE_ISSUER)
                .findFirst()
                .orElseThrow();
        AccountTransaction treasury = issueRows.stream()
                .filter(row -> row.getAccountType() == TREASURY)
                .findFirst()
                .orElseThrow();
        assertAll(
                () -> assertEquals(2, issueRows.size()),
                () -> assertTrue(issueRows.stream().allMatch(row -> row.getReason() == SHARE_ISSUE)),
                () -> assertEquals(1L,
                        issueRows.stream().map(AccountTransaction::getGroupId).distinct().count()),
                () -> assertEquals(0L,
                        issueRows.stream().mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(0L,
                        issueRows.stream().mapToLong(AccountTransaction::getShareDelta).sum()),
                () -> assertEquals(-TOTAL_SHARES, issuer.getShareDelta()),
                () -> assertEquals(TOTAL_SHARES, treasury.getShareDelta()),
                () -> assertEquals(88, jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM account_transaction WHERE player_id = ?",
                        Integer.class,
                        playerId))
        );
        assertAll(
                () -> assertEquals(41, botMembers.size()),
                () -> assertEquals(41, walletBalanceByMemberId.size()),
                () -> assertEquals(41, botConfigs.size()),
                () -> assertEquals(1L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getStrategy() == BotStrategyType.MM).count()),
                () -> assertEquals(5L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getParams().contains("\"alpha\": 0.1,")).count()),
                () -> assertEquals(8L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getParams().contains("\"alpha\": 0.15,")).count()),
                () -> assertEquals(3L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getParams().contains("\"alpha\": 0.25,")).count()),
                () -> assertEquals(14L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getStrategy() == BotStrategyType.MOMENTUM).count()),
                () -> assertEquals(10L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getStrategy() == BotStrategyType.PANIC).count()),
                () -> assertEquals(marketMakerShares, marketMakerHolding.getQuantity()),
                () -> assertEquals(0L, marketMakerHolding.getTotalCost()),
                () -> assertEquals(marketMakerFunding, walletBalanceByMemberId.get(marketMakerId)),
                () -> assertEquals(4_081L, directionalShares),
                () -> assertEquals(20_595_000L * Money.UNIT_PER_PT, directionalCash),
                () -> assertEquals(directionalFunding, directionalCash + directionalShares * listingPriceUnit),
                () -> assertEquals((10L + marketMakerMaxShares) * listingPriceUnit,
                        marketMakerFunding + marketMakerShares * listingPriceUnit),
                () -> assertEquals(TOTAL_SHARES, accountTransactionService.getTreasuryShares(playerId)
                        + holdingByMemberId.values().stream().mapToLong(Holding::getQuantity).sum()),
                () -> assertEquals(0L, orderRepository.count()),
                () -> assertEquals(0L, tradeRepository.count()),
                () -> assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM price_candle", Integer.class))
        );
        for (BotConfig config : botConfigs) {
            if (config.getStrategy() != BotStrategyType.MM) {
                Holding holding = holdingByMemberId.get(config.getBotId());
                long cash = walletBalanceByMemberId.get(config.getBotId());
                assertEquals(holding.getQuantity() * listingPriceUnit, holding.getTotalCost());
                long budget = cash + holding.getQuantity() * listingPriceUnit;
                assertEquals(budget / (2L * listingPriceUnit), holding.getQuantity());
            }
        }
        assertProvisioningLedger(transactionRows, SHARE_ISSUE, 2);
        assertProvisioningLedger(transactionRows, IPO_ALLOC, 2);
        assertProvisioningLedger(transactionRows, BOT_IPO_ALLOC, 41);
        assertProvisioningLedger(transactionRows, MM_FUNDING, 2);
        assertProvisioningLedger(transactionRows, BOT_FUNDING, 41);
        assertAll(
                () -> assertEquals(-marketMakerShares, transactionRows.stream()
                        .filter(row -> row.getReason() == IPO_ALLOC && row.getAccountType() == TREASURY)
                        .mapToLong(AccountTransaction::getShareDelta).sum()),
                () -> assertEquals(marketMakerShares, transactionRows.stream()
                        .filter(row -> row.getReason() == IPO_ALLOC && row.getAccountType() == USER)
                        .mapToLong(AccountTransaction::getShareDelta).sum()),
                () -> assertEquals(-directionalShares, transactionRows.stream()
                        .filter(row -> row.getReason() == BOT_IPO_ALLOC && row.getAccountType() == TREASURY)
                        .mapToLong(AccountTransaction::getShareDelta).sum()),
                () -> assertEquals(-marketMakerFunding, transactionRows.stream()
                        .filter(row -> row.getReason() == MM_FUNDING && row.getAccountType() == LIQUIDITY_POOL)
                        .mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(marketMakerFunding, transactionRows.stream()
                        .filter(row -> row.getReason() == MM_FUNDING && row.getAccountType() == USER)
                        .mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(-directionalCash, transactionRows.stream()
                        .filter(row -> row.getReason() == BOT_FUNDING && row.getAccountType() == LIQUIDITY_POOL)
                        .mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(directionalCash, transactionRows.stream()
                        .filter(row -> row.getReason() == BOT_FUNDING && row.getAccountType() == USER)
                        .mapToLong(AccountTransaction::getCashDelta).sum())
        );
        assertReplayIsConsistent();

        return player;
    }

    private void assertSeasonInput(Es0SeasonInputSnapshot input, int season) {
        assertAll(
                () -> assertEquals(season, input.getSeasonYear()),
                () -> assertEquals(380_000L, input.getAdjustedScoreSumMilli()),
                () -> assertEquals(38, input.getTeamGames()),
                () -> assertEquals(38, input.getAppearances()),
                () -> assertEquals("API_FOOTBALL", input.getStatsProvider()),
                () -> assertEquals("OPTA", input.getStrengthSource()),
                () -> assertEquals(STRENGTH_DATE, input.getStrengthSourceAsOfDate())
        );
    }

    private Member prepareTradingParticipants(Player player) {
        insertMember(BUYER_ID, "buyer", "USER");
        insertWallet(BUYER_ID, BUYER_INITIAL_BALANCE);

        Member buyer = memberRepository.findById(BUYER_ID).orElseThrow();

        accountTransactionService.record(null, List.of(
                new EntryLine(SEED, BONUS_POOL, null, null, -BUYER_INITIAL_BALANCE, 0L),
                new EntryLine(SEED, USER, buyer, null, BUYER_INITIAL_BALANCE, 0L)
        ));

        BotConfig marketMakerConfig = botConfigRepository
                .findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE).stream()
                .filter(botConfig -> botConfig.getStrategy() == BotStrategyType.MM)
                .findFirst()
                .orElseThrow();
        Member marketMaker = memberRepository.findById(marketMakerConfig.getBotId()).orElseThrow();
        walletRepository.findById(marketMaker.getId()).orElseThrow();
        holdingRepository.findById(new HoldingId(marketMaker.getId(), player.getId())).orElseThrow();

        return marketMaker;
    }

    private void assertProvisioningLedger(
            List<AccountTransaction> transactionRows,
            TransactionReason reason,
            int expectedRows
    ) {
        List<AccountTransaction> rows = transactionRows.stream()
                .filter(row -> row.getReason() == reason)
                .toList();

        assertAll(
                () -> assertEquals(expectedRows, rows.size()),
                () -> assertEquals(1L, rows.stream().map(AccountTransaction::getGroupId).distinct().count()),
                () -> assertEquals(0L, rows.stream().mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(0L, rows.stream().mapToLong(AccountTransaction::getShareDelta).sum())
        );
    }

    private void assertReplayIsConsistent() {
        IntegrityReport report = replayVerifier.verify();
        assertTrue(report.consistent(), () -> "mismatches=" + report.mismatches());
        assertTrue(report.mismatches().isEmpty());
    }

    private void expectCompetitionCatalogResponse() {
        expectJson(once(), "/leagues", competitionResponse());
    }

    private void expectJson(
            org.springframework.test.web.client.ExpectedCount count,
            String uri,
            String responseBody
    ) {
        server.expect(count, requestTo(uri))
                .andExpect(method(GET))
                .andRespond(withSuccess(responseBody, MediaType.APPLICATION_JSON));
    }

    private String competitionResponse() {
        return """
                {
                  "get": "leagues",
                  "parameters": {},
                  "errors": [],
                  "results": 1,
                  "paging": {"current": 1, "total": 1},
                  "response": [
                    {
                      "league": {"id": 39, "name": "Premier League", "type": "League"},
                      "country": {"name": "England", "code": "GB", "flag": "flag.png"},
                      "seasons": []
                    }
                  ]
                }
                """;
    }

    private void clearDatabase() {
        jdbcTemplate.execute("TRUNCATE TABLE account_transaction");
        List.of(
                "bot_input_observation",
                "bot_order_signal",
                "momentum_bot_state",
                "panic_bot_state",
                "value_trading_cycle_order",
                "value_trading_cycle",
                "value_bot_state",
                "mm_ladder_state",
                "bot_config",
                "price_candle",
                "trade",
                "orders",
                "holding",
                "wallet",
                "es0_season_competition",
                "es0_season_input",
                "fixture_listed_player",
                "player_match_stat",
                "player",
                "team",
                "league_strength_snapshot",
                "competition_classification",
                "competition",
                "member",
                "market_config"
        ).forEach(table -> jdbcTemplate.execute("DELETE FROM " + table));
    }

    private void insertMarketConfig(String key, String value) {
        jdbcTemplate.update(
                "INSERT INTO market_config (config_key, config_value) VALUES (?, ?)",
                key,
                value
        );
    }

    private void insertMember(long memberId, String name, String role) {
        jdbcTemplate.update(
                """
                INSERT INTO member
                    (id, email, password_hash, nickname, role, created_at)
                VALUES (?, ?, 'hash', ?, ?, ?)
                """,
                memberId,
                name + "@test.local",
                name,
                role,
                Timestamp.from(BASE_TIME)
        );
    }

    private void insertWallet(long memberId, long balance) {
        jdbcTemplate.update(
                """
                INSERT INTO wallet (member_id, balance, locked_balance, version)
                VALUES (?, ?, 0, 0)
                """,
                memberId,
                balance
        );
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockAndHttpConfig {

        @Bean
        ObjectMapper objectMapper() {
            return JsonMapper.builder().build();
        }

        @Bean
        Clock clock() {
            return Clock.fixed(BASE_TIME, ZoneOffset.UTC);
        }

        @Bean("apiFootballRestClientBuilder")
        RestClient.Builder apiFootballRestClientBuilder() {
            return RestClient.builder();
        }

        @Bean
        MockRestServiceServer mockRestServiceServer(
                @Qualifier("apiFootballRestClientBuilder") RestClient.Builder builder
        ) {
            return MockRestServiceServer.bindTo(builder)
                    .ignoreExpectOrder(true)
                    .build();
        }

        @Bean("apiFootballRestClient")
        RestClient apiFootballRestClient(
                @Qualifier("apiFootballRestClientBuilder") RestClient.Builder builder,
                MockRestServiceServer ignored
        ) {
            return builder.build();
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
                            TEAM_ID,
                            LEAGUE_ID,
                            38,
                            38,
                            38,
                            0,
                            7_000,
                            0,
                            3_420
                    ));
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
                    if (apiFootballTeamId != TEAM_ID) {
                        throw new IllegalArgumentException(
                                "unexpected teamId=" + apiFootballTeamId);
                    }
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
                    if (apiFootballTeamId != TEAM_ID) {
                        throw new IllegalArgumentException(
                                "unexpected teamId=" + apiFootballTeamId);
                    }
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
                throw new IllegalArgumentException(
                        "unexpected externalPlayerId=" + externalPlayerId);
            }
        }

        private static void requireExpectedSeason(int season) {
            if (season != 2023 && season != 2024) {
                throw new IllegalArgumentException("unexpected season=" + season);
            }
        }
    }
}
