package com.dfkef.footballstock.market.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.OrderRepository.OrderBookLevel;
import com.dfkef.footballstock.market.service.MarketQueryService;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({MarketQueryService.class, MarketConfigService.class, OrderRepositoryTest.TestClockConfig.class})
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

    @Autowired
    private TradeRepository tradeRepository;

    @Autowired
    private AccountTransactionRepository accountTransactionRepository;

    @Autowired
    private MarketQueryService marketQueryService;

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
                    (id, name, team, position, market_value_eur_k, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit,
                     bot_intensity, status, listed_at)
                VALUES (?, 'player', 'team', 'FW', 100000, 5000,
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
        insertOrder(10L, 1L, OrderSide.SELL, 5_000L, "NEW", BASE_TIME.plusSeconds(1));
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
        jdbcTemplate.update("UPDATE orders SET remaining_quantity = 3 WHERE id = 2");
        insertOrder(3L, 3L, OrderSide.BUY, 5_000L, "NEW", BASE_TIME);
        insertOrder(4L, 4L, OrderSide.BUY, 4_900L, "NEW", BASE_TIME);
        insertOrder(5L, 5L, OrderSide.SELL, 5_200L, "NEW", BASE_TIME);
        insertOrder(6L, 6L, OrderSide.SELL, 5_300L, "NEW", BASE_TIME);
        insertOrder(7L, 7L, OrderSide.SELL, 5_400L, "NEW", BASE_TIME);
        insertOrder(8L, 8L, OrderSide.SELL, 5_100L, "CANCELLED", BASE_TIME);
        insertOrder(9L, 1L, OrderSide.BUY, 5_200L, "FILLED", BASE_TIME);

        List<OrderBookLevel> levelList = orderRepository.findTopNByPlayerId(PLAYER_ID, 2L);

        assertEquals(4, levelList.size());
        assertLevel(levelList.get(0), OrderSide.BUY, 5_100L, 13L);
        assertLevel(levelList.get(1), OrderSide.BUY, 5_000L, 10L);
        assertLevel(levelList.get(2), OrderSide.SELL, 5_200L, 10L);
        assertLevel(levelList.get(3), OrderSide.SELL, 5_300L, 10L);
    }

    @Test
    @DisplayName("관리자 체결 조회는 매수·매도 참여 회원과 종목·UTC [시작, 종료) 조건을 페이지에 적용한다")
    void filtersTradePagesByParticipantPlayerAndHalfOpenUtcRange() {
        insertAnotherPlayer(2L);
        insertOrder(1L, 1L, OrderSide.BUY, 5_000L, "FILLED", BASE_TIME);
        insertOrder(2L, 2L, OrderSide.SELL, 5_000L, "FILLED", BASE_TIME);
        insertOrder(3L, 1L, OrderSide.SELL, 5_000L, "FILLED", BASE_TIME);
        insertOrder(4L, 3L, OrderSide.BUY, 5_000L, "FILLED", BASE_TIME);
        insertOrder(5L, 4L, OrderSide.SELL, 5_000L, "FILLED", BASE_TIME);
        insertOrder(6L, 1L, 2L, OrderSide.BUY, 5_000L, "FILLED", BASE_TIME);
        insertOrder(7L, 2L, 2L, OrderSide.SELL, 5_000L, "FILLED", BASE_TIME);
        Instant end = BASE_TIME.plusSeconds(60);
        insertTrade(1L, PLAYER_ID, 1L, 2L, 1L, 2L, BASE_TIME.minusSeconds(1));
        insertTrade(2L, PLAYER_ID, 1L, 2L, 1L, 2L, BASE_TIME);
        insertTrade(3L, PLAYER_ID, 4L, 3L, 3L, 1L, end.minusSeconds(1));
        insertTrade(4L, PLAYER_ID, 1L, 2L, 1L, 2L, end);
        insertTrade(5L, PLAYER_ID, 4L, 5L, 3L, 4L, BASE_TIME.plusSeconds(1));
        insertTrade(6L, 2L, 6L, 7L, 1L, 2L, BASE_TIME.plusSeconds(1));

        Page<Trade> first = tradeRepository.findAdminTrades(PLAYER_ID, 1L, BASE_TIME, end,
                PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id")));
        Page<Trade> second = tradeRepository.findAdminTrades(PLAYER_ID, 1L, BASE_TIME, end,
                PageRequest.of(1, 1, Sort.by(Sort.Direction.DESC, "id")));

        assertEquals(2L, first.getTotalElements());
        assertEquals(2, first.getTotalPages());
        assertEquals(List.of(3L), first.getContent().stream().map(Trade::getId).toList());
        assertEquals(List.of(2L), second.getContent().stream().map(Trade::getId).toList());
        assertEquals(end.minusSeconds(1), first.getContent().getFirst().getExecutedAt());
        assertEquals(BASE_TIME, second.getContent().getFirst().getExecutedAt());
        assertEquals(6L, tradeRepository.findAdminTrades(null, null, null, null,
                PageRequest.of(0, 20)).getTotalElements());
    }

    @Test
    @DisplayName("영수증은 조건에 맞는 그룹을 페이지로 고른 뒤 FEE·시스템 계좌까지 모든 행을 읽는다")
    void pagesMatchingReceiptGroupsAndFetchesEveryLineOfEachGroup() {
        insertAnotherPlayer(2L);
        Instant end = BASE_TIME.plusSeconds(60);
        insertReceipt("before-start", 1L, PLAYER_ID, BASE_TIME.minusSeconds(1));
        insertReceipt("included-start", 1L, PLAYER_ID, BASE_TIME);
        insertReceipt("included-later", 1L, PLAYER_ID, BASE_TIME.plusSeconds(1));
        insertReceipt("at-end", 1L, PLAYER_ID, end);
        insertReceipt("other-member", 3L, PLAYER_ID, BASE_TIME.plusSeconds(1));
        insertReceipt("other-player", 1L, 2L, BASE_TIME.plusSeconds(1));
        insertLedgerLine("fee-only", AccountType.USER, 1L, PLAYER_ID, -5L, 0L,
                TransactionReason.FEE, BASE_TIME.plusSeconds(1));
        insertLedgerLine("fee-only", AccountType.FEE_SINK, null, PLAYER_ID, 5L, 0L,
                TransactionReason.FEE, BASE_TIME.plusSeconds(1));

        Page<String> first = accountTransactionRepository.findReceiptGroupIds(
                1L, PLAYER_ID, TransactionReason.TRADE, AccountType.USER, BASE_TIME, end,
                PageRequest.of(0, 1));
        Page<String> second = accountTransactionRepository.findReceiptGroupIds(
                1L, PLAYER_ID, TransactionReason.TRADE, AccountType.USER, BASE_TIME, end,
                PageRequest.of(1, 1));

        assertEquals(2L, first.getTotalElements());
        assertEquals(2, first.getTotalPages());
        assertEquals(List.of("included-later"), first.getContent());
        assertEquals(List.of("included-start"), second.getContent());
        assertTrue(accountTransactionRepository.findReceiptGroupIds(
                null, PLAYER_ID, TransactionReason.TRADE, AccountType.FEE_SINK, BASE_TIME, end,
                PageRequest.of(0, 20)).isEmpty());
        assertEquals(4L, accountTransactionRepository.findReceiptGroupIds(
                null, PLAYER_ID, TransactionReason.FEE, AccountType.FEE_SINK, BASE_TIME, end,
                PageRequest.of(0, 20)).getTotalElements());
        for (String groupId : List.of("included-later", "included-start")) {
            List<AccountTransaction> lines = accountTransactionRepository.findReceiptLines(List.of(groupId));
            assertEquals(4, lines.size());
            assertTrue(lines.stream().allMatch(line -> groupId.equals(line.getGroupId())));
            assertEquals(List.of(TransactionReason.TRADE, TransactionReason.TRADE,
                    TransactionReason.FEE, TransactionReason.FEE),
                    lines.stream().map(AccountTransaction::getReason).toList());
            assertEquals(2L, lines.get(1).getMember().getId());
            assertEquals(AccountType.FEE_SINK, lines.getLast().getAccountType());
            assertNull(lines.getLast().getMember());
            assertEquals(PLAYER_ID, lines.getLast().getPlayer().getId());
            assertEquals(0L, lines.stream().mapToLong(AccountTransaction::getCashDelta).sum());
            assertEquals(0L, lines.stream().mapToLong(AccountTransaction::getShareDelta).sum());
        }
        assertEquals(7L, accountTransactionRepository.findReceiptGroupIds(
                null, null, null, null, null, null, PageRequest.of(0, 20)).getTotalElements());
    }

    @Test
    @DisplayName("회원 조회와 취소 대상 잠금은 소유자·종목·활성 상태를 지키고 생성 시각·ID로 정렬한다")
    void restrictsOwnedOrdersAndActiveCancellationTargets() {
        insertAnotherPlayer(2L);
        insertOrder(10L, 1L, OrderSide.BUY, 5_000L, "NEW", BASE_TIME.plusSeconds(1));
        insertOrder(40L, 1L, OrderSide.SELL, 5_000L, "PARTIALLY_FILLED", BASE_TIME);
        insertOrder(20L, 1L, OrderSide.BUY, 5_000L, "NEW", BASE_TIME);
        insertOrder(50L, 2L, OrderSide.BUY, 5_000L, "NEW", BASE_TIME);
        insertOrder(60L, 1L, OrderSide.BUY, 5_000L, "FILLED", BASE_TIME);
        insertOrder(70L, 1L, OrderSide.BUY, 5_000L, "CANCELLED", BASE_TIME);
        insertOrder(80L, 1L, 2L, OrderSide.BUY, 5_000L, "NEW", BASE_TIME);
        List<OrderStatus> active = List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED);

        assertEquals(10L, orderRepository.findByMemberIdAndId(1L, 10L).orElseThrow().getId());
        assertTrue(orderRepository.findByMemberIdAndId(2L, 10L).isEmpty());
        assertEquals(List.of(1L, 2L), orderRepository.findActivePlayerIds(1L, active));
        assertEquals(List.of(20L, 40L, 10L), orderRepository
                .findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(1L, PLAYER_ID, active)
                .stream().map(Order::getId).toList());
        assertEquals(List.of(60L), orderRepository.findByMemberIdAndStatusInOrderByCreatedAtDesc(
                1L, List.of(OrderStatus.FILLED)).stream().map(Order::getId).toList());
    }

    @Test
    @DisplayName("반대 호가 합계는 자기 주문·종료 주문·범위 밖 가격을 빼고 실제 잔량만 합산한다")
    void aggregatesEligibleOppositeLevelsFromRemainingQuantity() {
        insertOrder(1L, 1L, OrderSide.SELL, 4_900L, "NEW", BASE_TIME);
        insertOrder(2L, 2L, OrderSide.SELL, 5_000L, "NEW", BASE_TIME);
        insertOrder(3L, 3L, OrderSide.SELL, 5_000L, "PARTIALLY_FILLED", BASE_TIME);
        jdbcTemplate.update("UPDATE orders SET remaining_quantity = 3 WHERE id = 3");
        insertOrder(4L, 4L, OrderSide.SELL, 5_001L, "NEW", BASE_TIME);
        insertOrder(5L, 5L, OrderSide.SELL, 4_800L, "CANCELLED", BASE_TIME);
        insertOrder(6L, 6L, OrderSide.BUY, 5_000L, "NEW", BASE_TIME);

        List<OrderBookLevel> levels = orderRepository.findOppositePriceLevels(
                PLAYER_ID, 1L, OrderSide.SELL.name(), 5_000L);

        assertEquals(1, levels.size());
        assertLevel(levels.getFirst(), OrderSide.SELL, 5_000L, 13L);
        assertEquals(5_000L, orderRepository.findBestPriceExcludingMember(
                PLAYER_ID, OrderSide.SELL.name(), 1L).orElseThrow());
    }

    @Test
    void sumsRequestedPlayerVolumesWithinUtcDayIncludingOnlyStartBoundary() {
        insertAnotherPlayer(2L);
        insertAnotherPlayer(3L);
        insertAnotherPlayer(4L);
        for (long playerId : List.of(PLAYER_ID, 2L, 4L)) {
            insertOrder(playerId * 2, 1L, playerId, OrderSide.BUY, 5_000L, "FILLED", BASE_TIME);
            insertOrder(playerId * 2 + 1, 2L, playerId, OrderSide.SELL, 5_000L, "FILLED", BASE_TIME);
        }
        Instant nextDay = BASE_TIME.plusSeconds(86_400);
        insertTrade(1L, PLAYER_ID, 2L, 3L, 1L, 2L, BASE_TIME.minusSeconds(1));
        insertTrade(2L, PLAYER_ID, 2L, 3L, 1L, 2L, BASE_TIME);
        insertTrade(3L, PLAYER_ID, 2L, 3L, 1L, 2L, nextDay.minusSeconds(1));
        insertTrade(4L, PLAYER_ID, 2L, 3L, 1L, 2L, nextDay);
        insertTrade(5L, 2L, 4L, 5L, 1L, 2L, BASE_TIME.plusSeconds(1));
        insertTrade(6L, 4L, 8L, 9L, 1L, 2L, BASE_TIME.plusSeconds(1));
        jdbcTemplate.update("UPDATE trade SET quantity = CASE id WHEN 1 THEN 100 WHEN 2 THEN 3 "
                + "WHEN 3 THEN 5 WHEN 4 THEN 200 WHEN 5 THEN 7 WHEN 6 THEN 19 END");

        // Clock의 한국 날짜는 다음 날이어도 UTC [00:00, 다음 00:00)의 3+5주와 7주만 합산한다.
        assertEquals(Map.of(PLAYER_ID, 8L, 2L, 7L),
                marketQueryService.getTodayVolumes(List.of(PLAYER_ID, 2L, 3L)));
        assertEquals(Map.of(), marketQueryService.getTodayVolumes(List.of(3L)));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {
        @Bean
        Clock clock() {
            return Clock.fixed(BASE_TIME.plusSeconds(20 * 3_600), ZoneId.of("Asia/Seoul"));
        }
    }

    private void insertAnotherPlayer(long playerId) {
        jdbcTemplate.update("""
                INSERT INTO player
                    (id, name, team, position, market_value_eur_k, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                SELECT ?, name, team, position, market_value_eur_k, listing_price,
                       total_shares, es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at
                FROM player WHERE id = ?
                """, playerId, PLAYER_ID);
    }

    private void insertTrade(long id, long playerId, long buyOrderId, long sellOrderId,
            long buyerId, long sellerId, Instant executedAt) {
        jdbcTemplate.update("""
                INSERT INTO trade
                    (id, player_id, buy_order_id, sell_order_id, price, quantity,
                     buyer_id, seller_id, seller_cost_basis_unit, executed_at)
                VALUES (?, ?, ?, ?, 5000, 2, ?, ?, 0, ?)
                """, id, playerId, buyOrderId, sellOrderId, buyerId, sellerId, utcTimestamp(executedAt));
    }

    private void insertReceipt(String groupId, long memberId, long playerId, Instant createdAt) {
        insertLedgerLine(groupId, AccountType.USER, memberId, playerId, -1_000L, 2L,
                TransactionReason.TRADE, createdAt);
        insertLedgerLine(groupId, AccountType.USER, 2L, playerId, 1_000L, -2L,
                TransactionReason.TRADE, createdAt);
        insertLedgerLine(groupId, AccountType.USER, memberId, playerId, -5L, 0L,
                TransactionReason.FEE, createdAt);
        insertLedgerLine(groupId, AccountType.FEE_SINK, null, playerId, 5L, 0L,
                TransactionReason.FEE, createdAt);
    }

    private void insertLedgerLine(String groupId, AccountType accountType, Long memberId, long playerId,
            long cashDelta, long shareDelta, TransactionReason reason, Instant createdAt) {
        jdbcTemplate.update("""
                INSERT INTO account_transaction
                    (group_id, account_type, member_id, player_id, cash_delta, share_delta, reason, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, groupId, accountType.name(), memberId, playerId, cashDelta, shareDelta,
                reason.name(), utcTimestamp(createdAt));
    }

    private Timestamp utcTimestamp(Instant instant) {
        return Timestamp.valueOf(LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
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
        insertOrder(id, memberId, PLAYER_ID, side, price, status, createdAt);
    }

    private void insertOrder(long id, long memberId, long playerId, OrderSide side,
            long price, String status, Instant createdAt) {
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
                playerId,
                side.name(),
                price,
                status,
                Timestamp.from(createdAt),
                Timestamp.from(createdAt)
        );
    }
}
