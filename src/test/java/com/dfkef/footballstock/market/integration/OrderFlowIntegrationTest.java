package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.config.ClockConfig;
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
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        ClockConfig.class,
        MarketConfigService.class,
        AccountTransactionService.class,
        OrderValidator.class,
        TradeSettler.class,
        MatchingEngine.class,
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

    @BeforeEach
    void setUp() {
        // 이전 테스트의 실제 커밋 결과를 지운 뒤 동일한 초기 자산을 준비한다.
        jdbcTemplate.execute("TRUNCATE TABLE account_transaction");
        jdbcTemplate.execute("DELETE FROM trade");
        jdbcTemplate.execute("DELETE FROM orders");
        jdbcTemplate.execute("DELETE FROM holding");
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
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, name, team, position, market_value_eur_m, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit,
                     bot_intensity, status, listed_at)
                VALUES (?, 'player', 'team', 'FW', 100, 5000,
                        10000, 1000, 10, 'HIGH', 'LISTED', ?)
                """,
                PLAYER_ID,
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
