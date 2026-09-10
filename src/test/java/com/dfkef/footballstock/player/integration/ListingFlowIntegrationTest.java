package com.dfkef.footballstock.player.integration;

import static com.dfkef.footballstock.economy.domain.AccountType.BONUS_POOL;
import static com.dfkef.footballstock.economy.domain.AccountType.LIQUIDITY_POOL;
import static com.dfkef.footballstock.economy.domain.AccountType.SHARE_ISSUER;
import static com.dfkef.footballstock.economy.domain.AccountType.TREASURY;
import static com.dfkef.footballstock.economy.domain.AccountType.USER;
import static com.dfkef.footballstock.economy.domain.TransactionReason.BOT_FUNDING;
import static com.dfkef.footballstock.economy.domain.TransactionReason.IPO_ALLOC;
import static com.dfkef.footballstock.economy.domain.TransactionReason.MM_FUNDING;
import static com.dfkef.footballstock.economy.domain.TransactionReason.SEED;
import static com.dfkef.footballstock.economy.domain.TransactionReason.SHARE_ISSUE;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.service.BotProvisioningService;
import com.dfkef.footballstock.economy.domain.AccountTransaction;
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
import com.dfkef.footballstock.player.service.CompetitionImporter;
import com.dfkef.footballstock.player.service.Es0Calculator;
import com.dfkef.footballstock.player.service.HistoricalScoreNormalizer;
import com.dfkef.footballstock.player.service.LeagueStrengthCalculator;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.OptaSnapshotImporter;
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

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        ListingFlowIntegrationTest.TestClockAndHttpConfig.class,
        MarketConfigService.class,
        AccountTransactionService.class,
        TransactionReplayVerifier.class,
        CompetitionImporter.class,
        LeagueStrengthCalculator.class,
        OptaSnapshotImporter.class,
        StatScoreCalculator.class,
        HistoricalScoreNormalizer.class,
        Es0Calculator.class,
        BotProvisioningService.class,
        ListingService.class,
        OrderValidator.class,
        TradeSettler.class,
        MatchingEngine.class,
        OrderService.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
class ListingFlowIntegrationTest {

    private static final long EXTERNAL_PLAYER_ID = 276L;
    private static final long LEAGUE_ID = 39L;
    private static final long TEAM_ID = 50L;
    private static final long BUYER_ID = 1_001L;
    private static final long TOTAL_SHARES = 10_000L;
    private static final long BUYER_INITIAL_BALANCE = 100_000_000L;
    private static final Instant BASE_TIME = Instant.parse("2026-08-02T00:00:00Z");
    private static final LocalDate STRENGTH_DATE = LocalDate.parse("2026-07-31");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private CompetitionImporter competitionImporter;

    @Autowired
    private OptaSnapshotImporter optaSnapshotImporter;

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
    @DisplayName("3단계: 실제 MySQL에서 수집·강도 스냅샷·상장·발행 원장을 하나의 흐름으로 저장한다")
    void persistsCurrentStageThreeListingFlow(@TempDir Path tempDir) throws IOException {
        long playerId = listPlayerThroughStageThree(tempDir);

        assertCurrentStageThreeState(playerId);
    }

    @Test
    @DisplayName("3→4단계: 상장 서비스가 만든 종목을 주문 서비스가 그대로 체결하고 전체 원장을 재생한다")
    void tradesPlayerCreatedByStageThree(@TempDir Path tempDir) throws IOException {
        long playerId = listPlayerThroughStageThree(tempDir);
        Player listedPlayer = assertCurrentStageThreeState(playerId);

        Member marketMaker = prepareTradingParticipants(listedPlayer);
        long marketMakerId = marketMaker.getId();
        long marketMakerInitialShares = listedPlayer.getTotalShares() * 30L / 100L;
        assertReplayIsConsistent();

        OrderResponse sellResponse = orderService.placeOrder(
                marketMakerId,
                new OrderRequest(playerId, OrderSide.SELL, listedPlayer.getListingPrice(), 4L)
        );
        OrderResponse buyResponse = orderService.placeOrder(
                BUYER_ID,
                new OrderRequest(playerId, OrderSide.BUY, listedPlayer.getListingPrice() + 30L, 4L)
        );

        Trade trade = tradeRepository.findAll().getFirst();
        Order sellOrder = orderRepository.findById(sellResponse.orderId()).orElseThrow();
        Order buyOrder = orderRepository.findById(buyResponse.orderId()).orElseThrow();
        Holding buyerHolding = holdingRepository.findById(
                new HoldingId(BUYER_ID, playerId)
        ).orElseThrow();
        Holding marketMakerHolding = holdingRepository.findById(
                new HoldingId(marketMakerId, playerId)
        ).orElseThrow();

        assertAll(
                () -> assertEquals(playerId, trade.getPlayerId()),
                () -> assertEquals(listedPlayer.getListingPrice(), trade.getPrice()),
                () -> assertEquals(4L, trade.getQuantity()),
                () -> assertEquals(OrderStatus.FILLED, sellOrder.getStatus()),
                () -> assertEquals(OrderStatus.FILLED, buyOrder.getStatus()),
                () -> assertEquals(4L, buyerHolding.getQuantity()),
                () -> assertEquals(marketMakerInitialShares - 4L,
                        marketMakerHolding.getQuantity())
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

    private long listPlayerThroughStageThree(Path tempDir) throws IOException {
        expectCompetitionCatalogResponse();

        assertEquals(1, competitionImporter.importCompetitions());
        classificationRepository.save(CompetitionClassification.builder()
                .apiFootballLeagueId(LEAGUE_ID)
                .competitionType(CompetitionType.DOMESTIC_LEAGUE)
                .build());

        Path optaCsv = tempDir.resolve("opta.csv");
        Path crosswalkCsv = tempDir.resolve("approved-crosswalk.csv");
        Files.writeString(optaCsv, """
                opta_league_id,as_of_date,rank,overall_rating
                opta-epl,2026-07-31,1,92.000
                """);
        Files.writeString(crosswalkCsv, """
                opta_league_id,as_of_date,opta_rank,opta_overall_rating,api_football_league_id
                opta-epl,2026-07-31,1,92.000,39
                """);
        assertEquals(1, optaSnapshotImporter.importSnapshot(optaCsv, crosswalkCsv));

        return listingService.listPlayer(new ListingRequest(
                EXTERNAL_PLAYER_ID,
                "Erling Haaland",
                "https://media.api-sports.io/football/players/276.png",
                "Manchester City",
                "FW",
                50
        ), playerSeasonStatsProvider, listingDataProvider);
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
        BotConfig marketMakerConfig = botConfigs.stream()
                .filter(botConfig -> botConfig.getStrategy().equals("MM"))
                .findFirst()
                .orElseThrow();
        long marketMakerId = marketMakerConfig.getBotId();
        Holding marketMakerHolding = holdingRepository.findById(
                new HoldingId(marketMakerId, playerId)
        ).orElseThrow();
        long marketMakerShares = player.getTotalShares() * 30L / 100L;
        long marketMakerFunding = player.getListingPrice() * 10L * Money.UNIT_PER_PT;
        long directionalFunding = player.getListingPrice() * 8_200L * Money.UNIT_PER_PT;
        long conservativeFunding = botConfigs.stream()
                .filter(botConfig -> botConfig.getParams().contains("\"alpha\":0.10"))
                .mapToLong(botConfig -> walletBalanceByMemberId.get(botConfig.getBotId()))
                .sum();
        long neutralFunding = botConfigs.stream()
                .filter(botConfig -> botConfig.getParams().contains("\"alpha\":0.15"))
                .mapToLong(botConfig -> walletBalanceByMemberId.get(botConfig.getBotId()))
                .sum();
        long aggressiveFunding = botConfigs.stream()
                .filter(botConfig -> botConfig.getParams().contains("\"alpha\":0.25"))
                .mapToLong(botConfig -> walletBalanceByMemberId.get(botConfig.getBotId()))
                .sum();
        long momentumFunding = botConfigs.stream()
                .filter(botConfig -> botConfig.getStrategy().equals("MOMENTUM"))
                .mapToLong(botConfig -> walletBalanceByMemberId.get(botConfig.getBotId()))
                .sum();
        long panicFunding = botConfigs.stream()
                .filter(botConfig -> botConfig.getStrategy().equals("PANIC"))
                .mapToLong(botConfig -> walletBalanceByMemberId.get(botConfig.getBotId()))
                .sum();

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
                () -> assertEquals(1_000L, player.getDividendUnit()),
                () -> assertEquals(BotIntensity.HIGH, player.getBotIntensity()),
                () -> assertEquals(PlayerStatus.LISTED, player.getStatus()),
                () -> assertEquals(BASE_TIME, player.getListedAt())
        );

        assertEquals(2, inputs.size());
        assertSeasonInput(inputs.get(0), 2023);
        assertSeasonInput(inputs.get(1), 2024);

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
                () -> assertEquals(47, jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM account_transaction WHERE player_id = ?",
                        Integer.class,
                        playerId))
        );
        assertAll(
                () -> assertEquals(41, botMembers.size()),
                () -> assertEquals(41, walletBalanceByMemberId.size()),
                () -> assertEquals(41, botConfigs.size()),
                () -> assertEquals(1L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getStrategy().equals("MM")).count()),
                () -> assertEquals(5L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getParams().contains("\"alpha\":0.10")).count()),
                () -> assertEquals(8L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getParams().contains("\"alpha\":0.15")).count()),
                () -> assertEquals(3L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getParams().contains("\"alpha\":0.25")).count()),
                () -> assertEquals(14L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getStrategy().equals("MOMENTUM")).count()),
                () -> assertEquals(10L, botConfigs.stream()
                        .filter(botConfig -> botConfig.getStrategy().equals("PANIC")).count()),
                () -> assertEquals(marketMakerShares, marketMakerHolding.getQuantity()),
                () -> assertEquals(marketMakerFunding, walletBalanceByMemberId.get(marketMakerId)),
                () -> assertEquals(directionalFunding, walletBalanceByMemberId.entrySet().stream()
                        .filter(entry -> entry.getKey() != marketMakerId)
                        .mapToLong(Map.Entry::getValue)
                        .sum()),
                () -> assertEquals(directionalFunding * 12L / 100L, conservativeFunding),
                () -> assertEquals(directionalFunding * 20L / 100L, neutralFunding),
                () -> assertEquals(directionalFunding * 8L / 100L, aggressiveFunding),
                () -> assertEquals(directionalFunding * 35L / 100L, momentumFunding),
                () -> assertEquals(directionalFunding * 25L / 100L, panicFunding)
        );
        assertProvisioningLedger(transactionRows, SHARE_ISSUE, 2);
        assertProvisioningLedger(transactionRows, IPO_ALLOC, 2);
        assertProvisioningLedger(transactionRows, MM_FUNDING, 2);
        assertProvisioningLedger(transactionRows, BOT_FUNDING, 41);
        assertAll(
                () -> assertEquals(-marketMakerShares, transactionRows.stream()
                        .filter(row -> row.getReason() == IPO_ALLOC && row.getAccountType() == TREASURY)
                        .mapToLong(AccountTransaction::getShareDelta).sum()),
                () -> assertEquals(marketMakerShares, transactionRows.stream()
                        .filter(row -> row.getReason() == IPO_ALLOC && row.getAccountType() == USER)
                        .mapToLong(AccountTransaction::getShareDelta).sum()),
                () -> assertEquals(-marketMakerFunding, transactionRows.stream()
                        .filter(row -> row.getReason() == MM_FUNDING && row.getAccountType() == LIQUIDITY_POOL)
                        .mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(marketMakerFunding, transactionRows.stream()
                        .filter(row -> row.getReason() == MM_FUNDING && row.getAccountType() == USER)
                        .mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(-directionalFunding, transactionRows.stream()
                        .filter(row -> row.getReason() == BOT_FUNDING && row.getAccountType() == LIQUIDITY_POOL)
                        .mapToLong(AccountTransaction::getCashDelta).sum()),
                () -> assertEquals(directionalFunding, transactionRows.stream()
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
                .filter(botConfig -> botConfig.getStrategy().equals("MM"))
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
        List.of(
                "account_transaction",
                "bot_config",
                "trade",
                "orders",
                "holding",
                "wallet",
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
                            "FW"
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
