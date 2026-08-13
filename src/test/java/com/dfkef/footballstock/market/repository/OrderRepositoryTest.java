package com.dfkef.footballstock.market.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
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
@Disabled("2단계: Testcontainers MySQL 기본 저장·조회 테스트를 활성화한 뒤 실행")
class OrderRepositoryTest {

    private static final long PLAYER_ID = 1L;
    private static final Instant BASE_TIME = Instant.parse("2026-07-30T00:00:00Z");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    );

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
