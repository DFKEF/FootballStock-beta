package com.dfkef.footballstock.market.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.repository.OrderRepository.OrderBookLevel;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class OrderRepositoryTest {

    private static final long PLAYER_ID = 1L;
    private static final Instant BASE_TIME = Instant.parse("2026-07-30T00:00:00Z");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private OrderRepository orderRepository;

    @BeforeEach
    void setUp() {
        for (long memberId = 1L; memberId <= 8L; memberId++) {
            jdbcTemplate.update(
                    """
                    INSERT INTO member
                        (id, email, password_hash, nickname, role, created_at)
                    VALUES (?, ?, ?, ?, 'USER', ?)
                    """,
                    memberId,
                    "user" + memberId + "@test.local",
                    "hash",
                    "user" + memberId,
                    Timestamp.from(BASE_TIME)
            );
        }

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

    @Test
    @DisplayName("SELL 반대 호가는 지정가 이하의 열린 주문 중 가장 낮은 가격을 고른다")
    void selectsLowestEligibleOpenSellOrder() {
        insertOrder(1L, 1L, OrderSide.SELL, 4_900L, "FILLED", BASE_TIME);
        insertOrder(2L, 2L, OrderSide.SELL, 5_040L, "NEW", BASE_TIME);
        insertOrder(3L, 3L, OrderSide.SELL, 5_010L, "NEW", BASE_TIME);
        insertOrder(4L, 4L, OrderSide.SELL, 5_000L, "PARTIALLY_FILLED", BASE_TIME.plusSeconds(10));
        insertOrder(5L, 5L, OrderSide.BUY, 4_800L, "NEW", BASE_TIME);

        Order result = orderRepository.findBestCounterOrderForUpdate(
                PLAYER_ID, OrderSide.SELL.name(), 5_030L
        ).orElseThrow();

        assertEquals(4L, result.getId());
    }

    @Test
    @DisplayName("가격이 같으면 createdAt이 빠른 주문, 그마저 같으면 id가 작은 주문을 고른다")
    void breaksEqualPriceByCreatedAtThenId() {
        insertOrder(30L, 1L, OrderSide.SELL, 5_000L, "NEW", BASE_TIME.plusSeconds(1));
        insertOrder(40L, 2L, OrderSide.SELL, 5_000L, "NEW", BASE_TIME);
        insertOrder(20L, 3L, OrderSide.SELL, 5_000L, "NEW", BASE_TIME);

        Order result = orderRepository.findBestCounterOrderForUpdate(
                PLAYER_ID, OrderSide.SELL.name(), 5_030L
        ).orElseThrow();

        assertEquals(20L, result.getId());
    }

    @Test
    @DisplayName("BUY 반대 호가는 지정가 이상의 열린 주문 중 가장 높은 가격을 고른다")
    void selectsHighestEligibleOpenBuyOrder() {
        insertOrder(1L, 1L, OrderSide.BUY, 5_100L, "CANCELLED", BASE_TIME);
        insertOrder(2L, 2L, OrderSide.BUY, 4_980L, "NEW", BASE_TIME);
        insertOrder(3L, 3L, OrderSide.BUY, 5_010L, "NEW", BASE_TIME.plusSeconds(10));
        insertOrder(4L, 4L, OrderSide.BUY, 5_020L, "NEW", BASE_TIME.plusSeconds(20));
        insertOrder(5L, 5L, OrderSide.SELL, 5_200L, "NEW", BASE_TIME);

        Order result = orderRepository.findBestCounterOrderForUpdate(
                PLAYER_ID, OrderSide.BUY.name(), 5_000L
        ).orElseThrow();

        assertEquals(4L, result.getId());
    }

    @Test
    @DisplayName("SELL 반대 호가가 모두 지정가보다 높으면 주문을 반환하지 않는다")
    void excludesSellOrdersAboveLimitPrice() {
        insertOrder(1L, 1L, OrderSide.SELL, 5_031L, "NEW", BASE_TIME);
        insertOrder(2L, 2L, OrderSide.SELL, 5_100L, "NEW", BASE_TIME.plusSeconds(1));

        assertTrue(orderRepository.findBestCounterOrderForUpdate(
                PLAYER_ID, OrderSide.SELL.name(), 5_030L
        ).isEmpty());
    }

    @Test
    @DisplayName("BUY 반대 호가가 모두 지정가보다 낮으면 주문을 반환하지 않는다")
    void excludesBuyOrdersBelowLimitPrice() {
        insertOrder(1L, 1L, OrderSide.BUY, 4_999L, "NEW", BASE_TIME);
        insertOrder(2L, 2L, OrderSide.BUY, 4_900L, "NEW", BASE_TIME.plusSeconds(1));

        assertTrue(orderRepository.findBestCounterOrderForUpdate(
                PLAYER_ID, OrderSide.BUY.name(), 5_000L
        ).isEmpty());
    }

    @Test
    @DisplayName("활성 주문을 가격별로 합산하고 매수·매도에서 각각 상위 N개만 반환한다")
    void aggregatesAndLimitsOrderbookLevelsBySide() {
        insertOrder(1L, 1L, OrderSide.BUY, 5_100L, "NEW", BASE_TIME);
        insertOrder(2L, 2L, OrderSide.BUY, 5_100L, "PARTIALLY_FILLED", BASE_TIME);
        insertOrder(3L, 3L, OrderSide.BUY, 5_000L, "NEW", BASE_TIME);
        insertOrder(4L, 4L, OrderSide.BUY, 4_900L, "NEW", BASE_TIME);
        insertOrder(5L, 5L, OrderSide.SELL, 5_200L, "NEW", BASE_TIME);
        insertOrder(6L, 6L, OrderSide.SELL, 5_300L, "NEW", BASE_TIME);
        insertOrder(7L, 7L, OrderSide.SELL, 5_400L, "NEW", BASE_TIME);
        insertOrder(8L, 8L, OrderSide.SELL, 5_100L, "CANCELLED", BASE_TIME);
        insertOrder(9L, 1L, OrderSide.BUY, 5_200L, "FILLED", BASE_TIME);

        List<OrderBookLevel> levelList = orderRepository.findTopNByPlayerId(PLAYER_ID, 2L);

        assertEquals(4, levelList.size());
        assertLevel(levelList.get(0), OrderSide.BUY, 5_100L, 20L);
        assertLevel(levelList.get(1), OrderSide.BUY, 5_000L, 10L);
        assertLevel(levelList.get(2), OrderSide.SELL, 5_200L, 10L);
        assertLevel(levelList.get(3), OrderSide.SELL, 5_300L, 10L);
    }

    private void assertLevel(OrderBookLevel level, OrderSide side, long price, long quantity) {
        assertEquals(side.name(), level.getSide());
        assertEquals(price, level.getPrice());
        assertEquals(quantity, level.getQuantity());
    }

    private void insertOrder(
            long id,
            long memberId,
            OrderSide side,
            long price,
            String status,
            Instant createdAt
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO orders
                    (id, member_id, player_id, side, price, quantity,
                     remaining_quantity, status, fee_rate_snapshot_bp,
                     created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, 10, 10, ?, 25, ?, ?)
                """,
                id,
                memberId,
                PLAYER_ID,
                side.name(),
                price,
                status,
                Timestamp.from(createdAt),
                Timestamp.from(createdAt)
        );
    }
}
