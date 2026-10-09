package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.config.ClockConfig;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.HoldingId;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.dto.OrderModifyRequest;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.market.service.MatchingEngine;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.service.OrderExecutor;
import com.dfkef.footballstock.market.service.OrderValidator;
import com.dfkef.footballstock.market.service.TradeSettler;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.user.service.NotificationService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        ClockConfig.class,
        MarketConfigService.class,
        AccountTransactionService.class,
        OrderValidator.class,
        TradeSettler.class,
        MatchingEngine.class,
        OrderExecutor.class,
        NotificationService.class,
        OrderService.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
class OrderFlowIntegrationTest {

    private static final long BUYER_ID = 1L;
    private static final long SELLER_ID = 2L;
    private static final long PLAYER_ID = 1L;
    private static final long BUYER_INITIAL_BALANCE = 100_000_000L;
    private static final long SELLER_INITIAL_BALANCE = 1_000_000L;
    private static final long SELLER_INITIAL_COST = 50_000_000L;
    private static final Instant BASE_TIME = Instant.parse("2026-08-02T00:00:00Z");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private TradeRepository tradeRepository;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private HoldingRepository holdingRepository;

    @Autowired
    private AccountTransactionRepository accountTransactionRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private Clock clock;

    @MockitoSpyBean
    private AccountTransactionService accountTransactionService;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(BASE_TIME);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        // 이전 테스트의 실제 커밋 결과를 지운 뒤 동일한 초기 자산을 준비한다.
        jdbcTemplate.execute("TRUNCATE TABLE account_transaction");
        jdbcTemplate.execute("DELETE FROM trade");
        jdbcTemplate.execute("DELETE FROM orders");
        jdbcTemplate.execute("DELETE FROM holding");
        jdbcTemplate.execute("DELETE FROM notification");
        jdbcTemplate.execute("DELETE FROM wallet");
        jdbcTemplate.execute("DELETE FROM player");
        jdbcTemplate.execute("DELETE FROM member");

        insertMember(BUYER_ID, "buyer");
        insertMember(SELLER_ID, "seller");
        insertWallet(BUYER_ID, BUYER_INITIAL_BALANCE);
        insertWallet(SELLER_ID, SELLER_INITIAL_BALANCE);
        insertPlayer();
        insertHolding(SELLER_ID, 10L, SELLER_INITIAL_COST);
    }

    @Test
    @DisplayName("실제 MySQL에서 매도 maker와 매수 taker가 체결되면 상태·자산·거래 기록이 함께 반영된다")
    void settlesOrderFlowAtomicallyAtMakerPrice() {
        OrderResponse sellResponse = orderService.placeOrder(
                SELLER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.SELL, 5_000L, 4L)
        );

        assertEquals(OrderStatus.NEW.name(), sellResponse.status());
        assertEquals(0L, sellResponse.filledQuantity());
        assertEquals(4L, sellResponse.remainingQuantity());

        OrderResponse buyResponse = orderService.placeOrder(
                BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_030L, 4L)
        );

        assertEquals(OrderStatus.FILLED.name(), buyResponse.status());
        assertEquals(4L, buyResponse.filledQuantity());
        assertEquals(0L, buyResponse.remainingQuantity());

        Order sellOrder = orderRepository.findById(sellResponse.orderId()).orElseThrow();
        Order buyOrder = orderRepository.findById(buyResponse.orderId()).orElseThrow();
        assertEquals(OrderStatus.FILLED, sellOrder.getStatus());
        assertEquals(OrderStatus.FILLED, buyOrder.getStatus());
        assertEquals(0L, sellOrder.getRemainingQuantity());
        assertEquals(0L, buyOrder.getRemainingQuantity());

        List<Trade> trades = tradeRepository.findAll();
        assertEquals(1, trades.size());
        Trade trade = trades.getFirst();
        assertEquals(5_000L, trade.getPrice());
        assertEquals(4L, trade.getQuantity());
        assertEquals(buyOrder.getId(), trade.getBuyOrderId());
        assertEquals(sellOrder.getId(), trade.getSellOrderId());
        TradeInvariantAssertions.assertTrade(trade, buyOrder, sellOrder, sellOrder, 4L, 4L);

        Wallet buyerWallet = walletRepository.findById(BUYER_ID).orElseThrow();
        Wallet sellerWallet = walletRepository.findById(SELLER_ID).orElseThrow();
        assertEquals(79_950_000L, buyerWallet.getBalance());
        assertEquals(0L, buyerWallet.getLockedBalance());
        assertEquals(20_950_000L, sellerWallet.getBalance());
        assertEquals(0L, sellerWallet.getLockedBalance());

        Holding buyerHolding = holdingRepository.findById(
                new HoldingId(BUYER_ID, PLAYER_ID)
        ).orElseThrow();
        Holding sellerHolding = holdingRepository.findById(
                new HoldingId(SELLER_ID, PLAYER_ID)
        ).orElseThrow();
        assertEquals(4L, buyerHolding.getQuantity());
        assertEquals(0L, buyerHolding.getLockedQuantity());
        assertEquals(20_000_000L, buyerHolding.getTotalCost());
        assertEquals(6L, sellerHolding.getQuantity());
        assertEquals(0L, sellerHolding.getLockedQuantity());
        assertEquals(30_000_000L, sellerHolding.getTotalCost());

        List<AccountTransaction> transactions = accountTransactionRepository.findAll();
        assertEquals(5, transactions.size());
        assertEquals(0L, transactions.stream().mapToLong(AccountTransaction::getCashDelta).sum());
        assertEquals(0L, transactions.stream().mapToLong(AccountTransaction::getShareDelta).sum());
        assertEquals(1L, transactions.stream().map(AccountTransaction::getGroupId).distinct().count());
        assertTrue(transactions.stream().allMatch(row -> trade.getId().equals(row.getRefId())));
    }

    @Test
    @DisplayName("MM 매도는 교차·동일 가격을 전량 보류하고 대기 후 들어온 매수에 체결된다")
    void postOnlySellWaitsForIncomingBuy() {
        orderService.placeOrder(BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_200L, 2L));

        for (long price : List.of(5_100L, 5_200L)) {
            assertTrue(orderService.placePostOnlyOrder(SELLER_ID,
                    new OrderRequest(PLAYER_ID, OrderSide.SELL, price, 4L)).isEmpty());
        }

        assertEquals(1L, orderRepository.count());
        assertEquals(0L, tradeRepository.count());
        assertEquals(0L, accountTransactionRepository.count());
        assertEquals(SELLER_INITIAL_BALANCE, walletRepository.findById(SELLER_ID).orElseThrow().getBalance());
        Holding sellerHolding = holdingRepository.findById(new HoldingId(SELLER_ID, PLAYER_ID)).orElseThrow();
        assertEquals(10L, sellerHolding.getQuantity());
        assertEquals(0L, sellerHolding.getLockedQuantity());

        OrderResponse resting = orderService.placePostOnlyOrder(SELLER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.SELL, 5_250L, 4L)).orElseThrow();
        assertEquals(OrderStatus.NEW.name(), resting.status());
        assertEquals(4L, holdingRepository.findById(new HoldingId(SELLER_ID, PLAYER_ID))
                .orElseThrow().getLockedQuantity());

        orderService.placeOrder(BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_300L, 1L));

        assertEquals(5_250L, tradeRepository.findAll().getFirst().getPrice());
        assertEquals(1L, tradeRepository.count());
        assertEquals(3L, orderRepository.findById(resting.orderId()).orElseThrow().getRemainingQuantity());
    }

    @Test
    @DisplayName("MM 매수는 교차·동일 가격을 전량 보류하고 대기 후 들어온 매도에 체결된다")
    void postOnlyBuyWaitsForIncomingSell() {
        orderService.placeOrder(SELLER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.SELL, 4_900L, 2L));

        for (long price : List.of(5_000L, 4_900L)) {
            assertTrue(orderService.placePostOnlyOrder(BUYER_ID,
                    new OrderRequest(PLAYER_ID, OrderSide.BUY, price, 4L)).isEmpty());
        }

        assertEquals(1L, orderRepository.count());
        assertEquals(0L, tradeRepository.count());
        assertEquals(0L, accountTransactionRepository.count());
        Wallet buyerWallet = walletRepository.findById(BUYER_ID).orElseThrow();
        assertEquals(BUYER_INITIAL_BALANCE, buyerWallet.getBalance());
        assertEquals(0L, buyerWallet.getLockedBalance());

        OrderResponse resting = orderService.placePostOnlyOrder(BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 4_800L, 4L)).orElseThrow();
        assertEquals(OrderStatus.NEW.name(), resting.status());
        assertTrue(walletRepository.findById(BUYER_ID).orElseThrow().getLockedBalance() > 0L);

        orderService.placeOrder(SELLER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.SELL, 4_750L, 1L));

        assertEquals(4_800L, tradeRepository.findAll().getFirst().getPrice());
        assertEquals(1L, tradeRepository.count());
        assertEquals(3L, orderRepository.findById(resting.orderId()).orElseThrow().getRemainingQuantity());
    }

    @Test
    @DisplayName("분할 체결 수수료를 각각 올린 뒤 잔량 취소는 실제 남은 예약액만 해제한다")
    void partialFillsThenCancellationPreserveCashAndShares() {
        OrderResponse buy = orderService.placeOrder(BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_003L, 3L));
        orderService.placeOrder(SELLER_ID, new OrderRequest(PLAYER_ID, OrderSide.SELL, 5_003L, 1L));
        orderService.placeOrder(SELLER_ID, new OrderRequest(PLAYER_ID, OrderSide.SELL, 5_003L, 1L));

        Order partial = orderRepository.findById(buy.orderId()).orElseThrow();
        assertEquals(OrderStatus.PARTIALLY_FILLED, partial.getStatus());
        assertEquals(1L, partial.getRemainingQuantity());
        // 3주 예약 수수료 37,523; 1주씩 두 체결은 각각 12,508을 소모한다.
        assertEquals(5_015_507L, walletRepository.findById(BUYER_ID).orElseThrow().getLockedBalance());

        orderService.cancelOrder(BUYER_ID, buy.orderId());

        Wallet buyer = walletRepository.findById(BUYER_ID).orElseThrow();
        Wallet seller = walletRepository.findById(SELLER_ID).orElseThrow();
        assertEquals(89_968_984L, buyer.getBalance());
        assertEquals(0L, buyer.getLockedBalance());
        assertEquals(10_980_984L, seller.getBalance());
        assertEquals(OrderStatus.CANCELLED, orderRepository.findById(buy.orderId()).orElseThrow().getStatus());
        assertEquals(2L, tradeRepository.count());
        assertEquals(2L, holdingRepository.findById(new HoldingId(BUYER_ID, PLAYER_ID)).orElseThrow().getQuantity());
        assertEquals(8L, holdingRepository.findById(new HoldingId(SELLER_ID, PLAYER_ID)).orElseThrow().getQuantity());
        List<AccountTransaction> ledger = accountTransactionRepository.findAll();
        assertEquals(10, ledger.size());
        assertEquals(0L, ledger.stream().mapToLong(AccountTransaction::getCashDelta).sum());
        assertEquals(0L, ledger.stream().mapToLong(AccountTransaction::getShareDelta).sum());
        assertEquals(2L, ledger.stream().map(AccountTransaction::getGroupId).distinct().count());
    }

    @Test
    void failedReplacementPreservesOriginalOrderAndReservation() {
        OrderResponse original = orderService.placeOrder(BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_000L, 2L));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> orderService.modifyOrder(BUYER_ID, original.orderId(), new OrderModifyRequest(5_000L, 50L)));

        assertEquals(ErrorCode.INSUFFICIENT_BALANCE, failure.getErrorCode());
        Order unchanged = orderRepository.findById(original.orderId()).orElseThrow();
        assertEquals(OrderStatus.NEW, unchanged.getStatus());
        assertEquals(2L, unchanged.getRemainingQuantity());
        assertEquals(BASE_TIME, unchanged.getCreatedAt());
        assertEquals(1L, orderRepository.count());
        assertEquals(89_975_000L, walletRepository.findById(BUYER_ID).orElseThrow().getBalance());
        assertEquals(10_025_000L, walletRepository.findById(BUYER_ID).orElseThrow().getLockedBalance());
        assertEquals(0L, tradeRepository.count());
        assertEquals(0L, accountTransactionRepository.count());
    }

    @Test
    void replacementGetsNewPriorityAndOnlyItsOwnReservation() {
        OrderResponse original = orderService.placeOrder(BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_000L, 2L));
        when(clock.instant()).thenReturn(BASE_TIME.plusSeconds(60));

        OrderResponse replacement = orderService.modifyOrder(BUYER_ID, original.orderId(),
                new OrderModifyRequest(5_001L, 1L));

        assertNotEquals(original.orderId(), replacement.orderId());
        assertEquals(BASE_TIME.plusSeconds(60), replacement.createdAt());
        assertEquals(OrderStatus.CANCELLED, orderRepository.findById(original.orderId()).orElseThrow().getStatus());
        assertEquals(94_986_497L, walletRepository.findById(BUYER_ID).orElseThrow().getBalance());
        assertEquals(5_013_503L, walletRepository.findById(BUYER_ID).orElseThrow().getLockedBalance());
        assertEquals(2L, orderRepository.count());
    }

    @Test
    void ledgerFailureRollsBackMatchingAndRetryCommitsOnce() {
        OrderResponse maker = orderService.placeOrder(SELLER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.SELL, 5_000L, 1L));
        AtomicBoolean failOnce = new AtomicBoolean(true);
        doAnswer(invocation -> {
            Object groupId = invocation.callRealMethod();
            assertEquals(5, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM account_transaction", Integer.class));
            if (failOnce.getAndSet(false)) {
                throw new IllegalStateException("failure after real ledger write");
            }
            return groupId;
        }).when(accountTransactionService).record(any(), any());

        assertThrows(IllegalStateException.class, () -> orderService.placeOrder(BUYER_ID,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_000L, 1L)));

        assertEquals(1L, orderRepository.count());
        Order preservedMaker = orderRepository.findById(maker.orderId()).orElseThrow();
        assertEquals(OrderStatus.NEW, preservedMaker.getStatus());
        assertEquals(1L, preservedMaker.getRemainingQuantity());
        assertEquals(0L, tradeRepository.count());
        assertEquals(0L, accountTransactionRepository.count());
        assertEquals(BUYER_INITIAL_BALANCE, walletRepository.findById(BUYER_ID).orElseThrow().getBalance());
        assertEquals(0L, walletRepository.findById(BUYER_ID).orElseThrow().getLockedBalance());
        assertEquals(SELLER_INITIAL_BALANCE, walletRepository.findById(SELLER_ID).orElseThrow().getBalance());
        Holding seller = holdingRepository.findById(new HoldingId(SELLER_ID, PLAYER_ID)).orElseThrow();
        assertEquals(9L, seller.getQuantity());
        assertEquals(1L, seller.getLockedQuantity());
        assertEquals(SELLER_INITIAL_COST, seller.getTotalCost());
        assertTrue(holdingRepository.findById(new HoldingId(BUYER_ID, PLAYER_ID)).isEmpty());
        assertEquals(0, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM notification", Integer.class));

        orderService.placeOrder(BUYER_ID, new OrderRequest(PLAYER_ID, OrderSide.BUY, 5_000L, 1L));
        assertEquals(1L, tradeRepository.count());
        assertEquals(5L, accountTransactionRepository.count());
        assertEquals(OrderStatus.FILLED, orderRepository.findById(maker.orderId()).orElseThrow().getStatus());
    }

    @Test
    void concurrentOrdersForDifferentPlayersCannotOverspendOneWallet() throws Exception {
        insertPlayer(2L);
        jdbcTemplate.update("UPDATE wallet SET balance = 7500000 WHERE member_id = ?", BUYER_ID);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Object>> results = new ArrayList<>();
        var executor = Executors.newFixedThreadPool(2);
        try {
            for (long playerId : List.of(PLAYER_ID, 2L)) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("concurrent start timed out");
                    }
                    try {
                        return orderService.placeOrder(BUYER_ID,
                                new OrderRequest(playerId, OrderSide.BUY, 5_000L, 1L));
                    } catch (BusinessException failure) {
                        return failure.getErrorCode();
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            List<Object> outcomes = List.of(results.get(0).get(20, TimeUnit.SECONDS),
                    results.get(1).get(20, TimeUnit.SECONDS));
            assertEquals(1L, outcomes.stream().filter(OrderResponse.class::isInstance).count());
            assertEquals(1L, outcomes.stream().filter(ErrorCode.INSUFFICIENT_BALANCE::equals).count());
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
        Wallet wallet = walletRepository.findById(BUYER_ID).orElseThrow();
        assertEquals(2_487_500L, wallet.getBalance());
        assertEquals(5_012_500L, wallet.getLockedBalance());
        assertEquals(7_500_000L, wallet.getBalance() + wallet.getLockedBalance());
        assertEquals(1L, orderRepository.count());
        assertEquals(0L, tradeRepository.count());
    }

    @ParameterizedTest
    @CsvSource({"false, BUY", "false, SELL", "true, BUY", "true, SELL"})
    void nativeWithdrawalCheckRejectsBeforeReservation(boolean withdrawn, OrderSide side) {
        if (withdrawn) {
            jdbcTemplate.update("UPDATE member SET withdrawn_at = ? WHERE id = ?", Timestamp.from(BASE_TIME), SELLER_ID);
            BusinessException failure = assertThrows(BusinessException.class, () -> orderService.placeOrder(SELLER_ID,
                    new OrderRequest(PLAYER_ID, side, 5_000L, 1L)));
            assertEquals(ErrorCode.MEMBER_NOT_FOUND, failure.getErrorCode());
            assertEquals(0L, orderRepository.count());
            assertEquals(0L, walletRepository.findById(SELLER_ID).orElseThrow().getLockedBalance());
            assertEquals(0L, holdingRepository.findById(new HoldingId(SELLER_ID, PLAYER_ID)).orElseThrow().getLockedQuantity());
        } else {
            jdbcTemplate.update("UPDATE wallet SET balance = 10000000 WHERE member_id = ?", SELLER_ID);
            OrderResponse accepted = orderService.placeOrder(SELLER_ID,
                    new OrderRequest(PLAYER_ID, side, 5_000L, 1L));
            assertEquals(OrderStatus.NEW.name(), accepted.status());
            if (side == OrderSide.BUY) {
                assertEquals(5_012_500L, walletRepository.findById(SELLER_ID).orElseThrow().getLockedBalance());
            } else {
                assertEquals(1L, holdingRepository.findById(new HoldingId(SELLER_ID, PLAYER_ID)).orElseThrow().getLockedQuantity());
            }
        }
    }

    private void insertMember(long memberId, String name) {
        jdbcTemplate.update(
                """
                INSERT INTO member
                    (id, email, password_hash, nickname, role, created_at)
                VALUES (?, ?, 'hash', ?, 'USER', ?)
                """,
                memberId,
                name + "@test.local",
                name,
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

    private void insertPlayer() {
        insertPlayer(PLAYER_ID);
    }

    private void insertPlayer(long playerId) {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, name, team, position, market_value_eur_k, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit,
                     bot_intensity, status, listed_at)
                VALUES (?, 'player', 'team', 'FW', 100000, 5000,
                        10000, 1000, 10, 'HIGH', 'LISTED', ?)
                """,
                playerId,
                Timestamp.from(BASE_TIME)
        );
    }

    private void insertHolding(long memberId, long quantity, long totalCost) {
        jdbcTemplate.update(
                """
                INSERT INTO holding
                    (member_id, player_id, quantity, locked_quantity, total_cost, version)
                VALUES (?, ?, ?, 0, ?, 0)
                """,
                memberId,
                PLAYER_ID,
                quantity,
                totalCost
        );
    }
}
