package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.repository.ValueTradingCycleOrderRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/** {@link OrderService}의 접수·예약·매칭·취소·조회를 검증한다. */
class OrderServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-07-22T10:00:00Z");
    private static final long MEMBER_ID = 10L;
    private static final long PLAYER_ID = 1L;
    private static final String PLAYER_NAME = "Erling Haaland";

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private final MatchingEngine matchingEngine = mock(MatchingEngine.class);
    private final OrderValidator orderValidator = mock(OrderValidator.class);
    private final Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private final OrderService service = new OrderService(
            playerRepository, orderRepository, walletRepository, holdingRepository,
            new OrderExecutor(orderRepository, tradeRepository, memberRepository, walletRepository, holdingRepository,
                    marketConfigService, matchingEngine, orderValidator, clock),
            mock(ValueTradingCycleOrderRepository.class),
            mock(MarketMakerStrategy.class), clock);

    @BeforeEach
    void setUp() {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(MEMBER_ID);
        when(member.getRole()).thenReturn(Role.USER);
        when(memberRepository.getReferenceById(MEMBER_ID)).thenReturn(member);
        when(marketConfigService.getLong("fee_rate_bp")).thenReturn(25L);
    }

    /** 상장가 1,000pt LISTED 종목을 락 조회 경로(findWithLockById, D21)로 스텁한다. */
    private Player listedPlayer() {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getName()).thenReturn(PLAYER_NAME);
        when(player.getListingPrice()).thenReturn(1_000L);
        when(player.getStatus()).thenReturn(PlayerStatus.LISTED);
        when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));
        return player;
    }

    /** 잔액(unit)을 지정해 본인 지갑을 락 조회 경로(findWithLockByMemberId, §6.1)로 스텁한다. */
    private Wallet walletWithBalance(long balanceUnit) {
        Wallet wallet = mock(Wallet.class);
        when(wallet.getBalance()).thenReturn(balanceUnit);
        when(wallet.getLockedBalance()).thenReturn(0L);
        when(walletRepository.findWithLockByMemberId(MEMBER_ID)).thenReturn(Optional.of(wallet));
        return wallet;
    }

    @Test
    @DisplayName("MM 매수·매도는 교차 및 동일 가격의 상대 주문이 있으면 전량 보류한다")
    void postOnlyRejectsCrossingAndEqualPricesWithoutSideEffects() {
        listedPlayer();
        Order opposite = mock(Order.class);
        for (OrderSide side : OrderSide.values()) {
            for (long price : side == OrderSide.BUY ? List.of(1_000L, 1_001L) : List.of(1_000L, 999L)) {
                OrderRequest request = new OrderRequest(PLAYER_ID, side, price, 10L);
                OrderSide counterSide = side == OrderSide.BUY ? OrderSide.SELL : OrderSide.BUY;
                when(orderRepository.findBestCounterOrderForUpdate(PLAYER_ID, counterSide.name(), price))
                        .thenReturn(Optional.of(opposite));

                assertTrue(service.placePostOnlyOrder(MEMBER_ID, request).isEmpty());

                verify(orderRepository, never()).save(any());
                verifyNoInteractions(walletRepository, holdingRepository, matchingEngine);
                clearInvocations(orderRepository, walletRepository, holdingRepository, matchingEngine);
            }
        }
    }

    @Test
    @DisplayName("MM 대기 가능한 주문은 일반 접수 경로에서 예약하고 매칭한다")
    void postOnlyAcceptsNonCrossingOrder() {
        Player player = listedPlayer();
        Wallet wallet = walletWithBalance(20_000_000L);
        Order persisted = mock(Order.class);
        when(persisted.getId()).thenReturn(7L);
        when(persisted.getPlayer()).thenReturn(player);
        when(persisted.getSide()).thenReturn(OrderSide.BUY);
        when(persisted.getPrice()).thenReturn(1_000L);
        when(persisted.getQuantity()).thenReturn(1L);
        when(persisted.getRemainingQuantity()).thenReturn(1L);
        when(persisted.getStatus()).thenReturn(OrderStatus.NEW);
        when(persisted.getCreatedAt()).thenReturn(FIXED_NOW);
        when(orderRepository.save(any(Order.class))).thenReturn(persisted);

        Optional<OrderResponse> result = service.placePostOnlyOrder(
                MEMBER_ID, new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_000L, 1L));

        assertTrue(result.isPresent());
        verify(wallet).reserve(1_002_500L);
        verify(orderRepository).save(any(Order.class));
        verify(matchingEngine).match(persisted);
    }

    @Nested
    @DisplayName("placeOrder — 접수 (§6.2)")
    class PlaceOrder {

        @Test
        @DisplayName("없는 종목이면 PLAYER_NOT_FOUND")
        void unknownPlayerIsRejected() {
            // given — playerRepository는 스텁하지 않음 → 락 조회가 빈 값을 돌려준다
            OrderRequest request = new OrderRequest(999L, OrderSide.BUY, 1_000L, 10L);

            // when & then
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.placeOrder(MEMBER_ID, request));
            assertEquals(ErrorCode.PLAYER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("SUSPENDED 종목은 선수 락 직후 신규 주문을 거절한다")
        void suspendedPlayerIsRejected() {
            Player player = listedPlayer();
            when(player.getStatus()).thenReturn(PlayerStatus.SUSPENDED);
            OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_000L, 10L);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.placeOrder(MEMBER_ID, request));

            assertEquals(ErrorCode.PLAYER_NOT_LISTED, ex.getErrorCode());
            verify(memberRepository, never()).getReferenceById(anyLong());
            verify(orderRepository, never()).save(any());
            verify(matchingEngine, never()).match(any());
        }

        @Test
        @DisplayName("OFF 종목에서는 BOT 신규 주문을 거절한다")
        void rejectsBotOrderWhenIntensityIsOff() {
            Player player = listedPlayer();
            when(player.getBotIntensity()).thenReturn(BotIntensity.OFF);
            Member bot = mock(Member.class);
            when(bot.getRole()).thenReturn(Role.BOT);
            when(memberRepository.getReferenceById(MEMBER_ID)).thenReturn(bot);
            OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_000L, 10L);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.placeOrder(MEMBER_ID, request));

            assertEquals(ErrorCode.BOT_TRADING_DISABLED, ex.getErrorCode());
            verify(orderRepository, never()).save(any());
            verify(matchingEngine, never()).match(any());
        }

        @Test
        @DisplayName("OFF 종목에서도 USER 신규 주문은 접수한다")
        void acceptsUserOrderWhenIntensityIsOff() {
            Player player = listedPlayer();
            when(player.getBotIntensity()).thenReturn(BotIntensity.OFF);
            walletWithBalance(2_000_000L);
            Order persisted = mock(Order.class);
            when(persisted.getId()).thenReturn(7L);
            when(persisted.getPlayer()).thenReturn(player);
            when(persisted.getSide()).thenReturn(OrderSide.BUY);
            when(persisted.getPrice()).thenReturn(1_000L);
            when(persisted.getStatus()).thenReturn(OrderStatus.NEW);
            when(persisted.getQuantity()).thenReturn(1L);
            when(persisted.getRemainingQuantity()).thenReturn(1L);
            when(persisted.getCreatedAt()).thenReturn(FIXED_NOW);
            when(orderRepository.save(any(Order.class))).thenReturn(persisted);
            when(matchingEngine.match(any(Order.class))).thenReturn(List.of());

            service.placeOrder(MEMBER_ID, new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_000L, 1L));

            verify(orderRepository).save(any(Order.class));
            verify(matchingEngine).match(any(Order.class));
        }

        @Test
        @DisplayName("검증 실패(가격 밴드)면 주문 INSERT도 매칭도 없어야 한다 — 검증은 예약·저장보다 먼저")
        void bandViolationInsertsNothing() {
            // given — validator가 밴드 위반으로 던지는 상황을 스텁
            listedPlayer();
            walletWithBalance(100_000_000L);
            doThrow(new BusinessException(ErrorCode.PRICE_OUT_OF_BAND))
                    .when(orderValidator).validatePriceBand(anyLong(), anyLong());
            OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_400L, 10L);

            // when
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.placeOrder(MEMBER_ID, request));

            // then — §6.2 순서: 검증 → 예약 → INSERT → 매칭. 검증에서 끊기면 뒤는 전부 없음
            assertEquals(ErrorCode.PRICE_OUT_OF_BAND, ex.getErrorCode());
            verify(orderRepository, never()).save(any());
            verify(matchingEngine, never()).match(any());
        }

        @Test
        @DisplayName("BUY 예약 경계: 잔액이 대금은 되지만 수수료 몫 1unit이 모자라면 INSUFFICIENT_BALANCE")
        void balanceMustCoverFeeToo() {
            // given — 1,100pt × 10주 = 11,000pt = 11,000,000 unit
            //          예약 필요액 = 11,000,000 × 1.0025(25bp) = 11,027,500 unit (§4.1)
            //          잔액을 딱 1 unit 모자라게: 11,027,499
            listedPlayer();
            Wallet wallet = walletWithBalance(11_027_499L);
            doThrow(new BusinessException(ErrorCode.INSUFFICIENT_BALANCE))
                    .when(wallet).reserve(11_027_500L);
            OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_100L, 10L);

            // when & then — 대금(11,000,000)만 검사하는 구현이면 여기서 초록이 나와버린다.
            // 수수료 포함 예약이 명세다.
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.placeOrder(MEMBER_ID, request));
            assertEquals(ErrorCode.INSUFFICIENT_BALANCE, ex.getErrorCode());
            verify(wallet).reserve(11_027_500L);
            verify(orderRepository, never()).save(any());
        }

        @Test
        @DisplayName("정상 접수: 잔액이 정확히 예약 필요액이면 접수 — NEW로 INSERT, 밴드 검증 위임, 매칭 호출")
        void acceptsWhenBalanceExactlyCoversReservation() {
            // given — 예약 필요액과 정확히 같은 잔액 11,027,500 unit (경계의 통과 쪽)
            Player player = listedPlayer();
            Wallet wallet = walletWithBalance(11_027_500L);

            // save는 id가 채워진 영속 인스턴스를 돌려준다(JPA 관례) — 서비스는 반환
            // 인스턴스를 써야 한다. 원본 인스턴스의 id는 null이라 응답을 못 만든다.
            Order persisted = mock(Order.class);
            when(persisted.getId()).thenReturn(7L);
            when(persisted.getPlayer()).thenReturn(player);
            when(persisted.getSide()).thenReturn(OrderSide.BUY);
            when(persisted.getPrice()).thenReturn(1_100L);
            when(persisted.getStatus()).thenReturn(OrderStatus.NEW);
            when(persisted.getQuantity()).thenReturn(10L);
            when(persisted.getRemainingQuantity()).thenReturn(10L);
            when(persisted.getCreatedAt()).thenReturn(FIXED_NOW);
            when(orderRepository.save(any(Order.class))).thenReturn(persisted);
            when(matchingEngine.match(any(Order.class))).thenReturn(List.of());   // 반대편 호가 없음

            OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_100L, 10L);

            // when
            OrderResponse response = service.placeOrder(MEMBER_ID, request);

            // then ① 밴드 검증 위임 — 기준가는 상장가 1,000pt (체결 이력 조회 수단이 아직 없음)
            verify(orderValidator).validatePriceBand(1_100L, 1_000L);

            // then ② INSERT된 주문의 내용 (D21: createdAt은 주입된 Clock 경유)
            ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
            verify(orderRepository).save(captor.capture());
            Order inserted = captor.getValue();
            assertEquals(OrderSide.BUY, inserted.getSide());
            assertEquals(1_100L, inserted.getPrice());
            assertEquals(10L, inserted.getQuantity());
            assertEquals(10L, inserted.getRemainingQuantity());   // 접수 시점 잔량 = 전량
            assertEquals(OrderStatus.NEW, inserted.getStatus());
            assertEquals(25, inserted.getFeeRateSnapshotBp());
            assertEquals(FIXED_NOW, inserted.getCreatedAt());
            assertEquals(FIXED_NOW, inserted.getUpdatedAt());

            verify(wallet).reserve(11_027_500L);
            verify(orderValidator).validateSelfCross(OrderSide.BUY, 1_100L, null);

            // then ③ 접수와 매칭은 한 흐름 (D21) — 매칭이 반드시 호출된다
            verify(matchingEngine).match(any(Order.class));

            // then ④ 응답 — 체결 0건이므로 잔량 전량, 체결 수량 0
            assertEquals(7L, response.orderId());
            assertEquals("NEW", response.status());
            assertEquals(0L, response.filledQuantity());
            assertEquals(10L, response.remainingQuantity());
        }

        @Test
        @DisplayName("SELL 주문은 보유 수량을 예약하고 매칭을 시작한다")
        void sellOrderReservesHolding() {
            Player player = listedPlayer();
            Holding holding = mock(Holding.class);
            when(holdingRepository.findWithLockByMemberIdAndPlayerId(MEMBER_ID, PLAYER_ID))
                    .thenReturn(Optional.of(holding));

            Order persisted = mock(Order.class);
            when(persisted.getId()).thenReturn(8L);
            when(persisted.getPlayer()).thenReturn(player);
            when(persisted.getSide()).thenReturn(OrderSide.SELL);
            when(persisted.getPrice()).thenReturn(1_100L);
            when(persisted.getStatus()).thenReturn(OrderStatus.NEW);
            when(persisted.getQuantity()).thenReturn(10L);
            when(persisted.getRemainingQuantity()).thenReturn(10L);
            when(persisted.getCreatedAt()).thenReturn(FIXED_NOW);
            when(orderRepository.save(any(Order.class))).thenReturn(persisted);
            when(matchingEngine.match(any(Order.class))).thenReturn(List.of());

            OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.SELL, 1_100L, 10L);

            OrderResponse response = service.placeOrder(MEMBER_ID, request);

            verify(holding).reserve(10L);
            verify(orderValidator).validateSelfCross(OrderSide.SELL, 1_100L, null);
            verify(matchingEngine).match(any(Order.class));
            assertEquals(
                    new OrderResponse(8L, PLAYER_ID, PLAYER_NAME, "SELL", 1_100L,
                            10L, "NEW", 0L, 10L, FIXED_NOW),
                    response);
        }
    }

    @Nested
    @DisplayName("cancelOrder — 취소 (D21: 같은 선수 락)")
    class CancelOrder {

        /** 취소 대상 주문 mock — 소유자·상태·잔량을 지정한다. */
        private Order orderOwnedBy(long ownerId, OrderStatus status, long remaining) {
            Member owner = mock(Member.class);
            when(owner.getId()).thenReturn(ownerId);
            Player player = listedPlayer();

            Order order = mock(Order.class);
            when(order.getId()).thenReturn(7L);
            when(order.getMember()).thenReturn(owner);
            when(order.getPlayer()).thenReturn(player);
            when(order.getSide()).thenReturn(OrderSide.BUY);
            when(order.getPrice()).thenReturn(1_100L);
            when(order.getQuantity()).thenReturn(10L);
            when(order.getRemainingQuantity()).thenReturn(remaining);
            when(order.getStatus()).thenReturn(status);
            when(order.getFeeRateSnapshotBp()).thenReturn(25);
            when(orderRepository.findPlayerIdByOrderId(7L)).thenReturn(Optional.of(PLAYER_ID));
            when(orderRepository.findWithLockById(7L)).thenReturn(Optional.of(order));
            if (status == OrderStatus.FILLED || status == OrderStatus.CANCELLED) {
                doThrow(new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE))
                        .when(order).cancel(any());
            }
            return order;
        }

        @Test
        @DisplayName("없는 주문이면 ORDER_NOT_FOUND")
        void unknownOrder() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.cancelOrder(MEMBER_ID, 404L));
            assertEquals(ErrorCode.ORDER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("남의 주문은 취소할 수 없다 — 존재를 드러내지 않도록 ORDER_NOT_FOUND")
        void otherMembersOrder() {
            // given — 주문 소유자는 99번, 요청자는 10번
            orderOwnedBy(99L, OrderStatus.NEW, 10L);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.cancelOrder(MEMBER_ID, 7L));
            assertEquals(ErrorCode.ORDER_NOT_FOUND, ex.getErrorCode());
        }

        @Test
        @DisplayName("이미 FILLED면 ORDER_NOT_CANCELABLE")
        void filledOrderIsNotCancelable() {
            orderOwnedBy(MEMBER_ID, OrderStatus.FILLED, 0L);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.cancelOrder(MEMBER_ID, 7L));
            assertEquals(ErrorCode.ORDER_NOT_CANCELABLE, ex.getErrorCode());
        }

        @Test
        @DisplayName("이미 CANCELLED면 ORDER_NOT_CANCELABLE — 두 번 취소 금지")
        void cancelledOrderIsNotCancelable() {
            orderOwnedBy(MEMBER_ID, OrderStatus.CANCELLED, 6L);

            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.cancelOrder(MEMBER_ID, 7L));
            assertEquals(ErrorCode.ORDER_NOT_CANCELABLE, ex.getErrorCode());
        }

        @Test
        @DisplayName("활성 주문(PARTIALLY_FILLED 포함)은 본인이 취소할 수 있다")
        void activeOrderCancels() {
            // given — 10주 중 4주 체결, 잔량 6주. 예약 해제량(6주 몫)의 상태 단언은
            // Wallet 상태 변경 메서드가 생긴 뒤 추가한다 (클래스 javadoc 5번 항목).
            Order order = orderOwnedBy(MEMBER_ID, OrderStatus.PARTIALLY_FILLED, 6L);
            Trade trade = mock(Trade.class);
            when(trade.getQuantity()).thenReturn(4L);
            when(tradeRepository.findAllByBuyOrderId(7L)).thenReturn(List.of(trade));
            Wallet wallet = walletWithBalance(0L);

            assertDoesNotThrow(() -> service.cancelOrder(MEMBER_ID, 7L));
            verify(order).cancel(FIXED_NOW);
            verify(wallet).releaseReserved(6_616_500L);
        }

        @Test
        @DisplayName("봇·선수의 활성 주문을 모두 취소하고 매수·매도 예약을 전액 해제한다")
        void cancelsAllActiveOrdersForBotAndPlayer() {
            Player assignedPlayer = listedPlayer();
            Player otherPlayer = mock(Player.class);
            when(otherPlayer.getId()).thenReturn(99L);

            Order activeBuy = bulkOrder(
                    11L, assignedPlayer, OrderSide.BUY, OrderStatus.NEW, 1_100L, 2L, 25);
            Order activeSell = bulkOrder(
                    12L, assignedPlayer, OrderSide.SELL, OrderStatus.PARTIALLY_FILLED, 900L, 4L, 25);
            Order secondActiveBuy = bulkOrder(
                    15L, assignedPlayer, OrderSide.BUY, OrderStatus.PARTIALLY_FILLED, 800L, 3L, 25);
            Order secondActiveSell = bulkOrder(
                    16L, assignedPlayer, OrderSide.SELL, OrderStatus.NEW, 950L, 6L, 25);
            Order filled = bulkOrder(
                    13L, assignedPlayer, OrderSide.BUY, OrderStatus.FILLED, 1_000L, 0L, 25);
            Order otherPlayersOrder = bulkOrder(
                    14L, otherPlayer, OrderSide.BUY, OrderStatus.NEW, 1_000L, 3L, 25);

            when(orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                    MEMBER_ID,
                    PLAYER_ID,
                    List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED)
            )).thenReturn(List.of(activeBuy, activeSell, secondActiveBuy, secondActiveSell));

            Wallet wallet = mock(Wallet.class);
            Holding holding = mock(Holding.class);
            when(walletRepository.findWithLockByMemberId(MEMBER_ID)).thenReturn(Optional.of(wallet));
            when(holdingRepository.findWithLockByMemberIdAndPlayerId(MEMBER_ID, PLAYER_ID))
                    .thenReturn(Optional.of(holding));

            assertDoesNotThrow(() -> service.cancelActiveOrders(MEMBER_ID, PLAYER_ID));

            verify(activeBuy).cancel(FIXED_NOW);
            verify(activeSell).cancel(FIXED_NOW);
            verify(secondActiveBuy).cancel(FIXED_NOW);
            verify(secondActiveSell).cancel(FIXED_NOW);
            verify(filled, never()).cancel(any());
            verify(otherPlayersOrder, never()).cancel(any());
            verify(wallet).releaseReserved(4_611_500L);
            verify(holding).releaseReserved(10L);
        }

        @Test
        @DisplayName("부분 체결마다 올림된 수수료를 제외하고 실제 남은 매수 예약액만 해제한다")
        void releasesActualBuyReservationAfterSplitPartialFills() {
            Player player = listedPlayer();
            Order activeBuy = bulkOrder(
                    17L, player, OrderSide.BUY, OrderStatus.PARTIALLY_FILLED, 9_967L, 1L, 25);
            when(activeBuy.getQuantity()).thenReturn(6L);
            when(orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                    MEMBER_ID,
                    PLAYER_ID,
                    List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED)
            )).thenReturn(List.of(activeBuy));

            List<Trade> partialFillList = java.util.stream.LongStream.range(0L, 5L)
                    .mapToObj(index -> {
                        Trade trade = mock(Trade.class);
                        when(trade.getBuyOrderId()).thenReturn(17L);
                        when(trade.getQuantity()).thenReturn(1L);
                        return trade;
                    })
                    .toList();
            when(tradeRepository.findAllByBuyOrderId(17L)).thenReturn(partialFillList);

            Wallet wallet = mock(Wallet.class);
            when(walletRepository.findWithLockByMemberId(MEMBER_ID)).thenReturn(Optional.of(wallet));

            service.cancelActiveOrders(MEMBER_ID, PLAYER_ID);

            verify(wallet).releaseReserved(9_991_915L);
        }

        private Order bulkOrder(
                long orderId,
                Player player,
                OrderSide side,
                OrderStatus status,
                long price,
                long remainingQuantity,
                int feeRateSnapshotBp
        ) {
            Order order = mock(Order.class);
            when(order.getId()).thenReturn(orderId);
            when(order.getPlayer()).thenReturn(player);
            when(order.getSide()).thenReturn(side);
            when(order.getStatus()).thenReturn(status);
            when(order.getPrice()).thenReturn(price);
            when(order.getQuantity()).thenReturn(remainingQuantity);
            when(order.getRemainingQuantity()).thenReturn(remainingQuantity);
            when(order.getFeeRateSnapshotBp()).thenReturn(feeRateSnapshotBp);
            return order;
        }
    }

    @Nested
    @DisplayName("cancelActiveBotOrders — 종목의 봇 주문 일괄 취소")
    class CancelActiveBotOrders {

        @Test
        @DisplayName("없는 종목이면 PLAYER_NOT_FOUND")
        void rejectsMissingPlayer() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.cancelActiveBotOrders(PLAYER_ID));

            assertEquals(ErrorCode.PLAYER_NOT_FOUND, ex.getErrorCode());
            verify(orderRepository, never())
                    .findWithLockByPlayerIdAndBotRoleAndStatusInOrderByMemberIdAscCreatedAtAscIdAsc(
                            anyLong(), any());
        }

        @Test
        @DisplayName("활성 봇 주문을 회원별로 합산해 회원 ID 순으로 예약 자산을 해제한다")
        void cancelsAndReleasesReservationsByBotMember() {
            listedPlayer();
            Order memberTwentyBuy = botOrder(20L, OrderSide.BUY, 1_000L, 2L, 25);
            Order memberTenSell = botOrder(10L, OrderSide.SELL, 900L, 3L, 25);
            Order memberTenBuy = botOrder(10L, OrderSide.BUY, 500L, 1L, 25);
            when(orderRepository.findWithLockByPlayerIdAndBotRoleAndStatusInOrderByMemberIdAscCreatedAtAscIdAsc(
                    PLAYER_ID,
                    List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED)
            )).thenReturn(List.of(memberTenSell, memberTenBuy, memberTwentyBuy));

            Wallet memberTenWallet = mock(Wallet.class);
            Wallet memberTwentyWallet = mock(Wallet.class);
            Holding memberTenHolding = mock(Holding.class);
            when(walletRepository.findWithLockByMemberId(10L)).thenReturn(Optional.of(memberTenWallet));
            when(walletRepository.findWithLockByMemberId(20L)).thenReturn(Optional.of(memberTwentyWallet));
            when(holdingRepository.findWithLockByMemberIdAndPlayerId(10L, PLAYER_ID))
                    .thenReturn(Optional.of(memberTenHolding));

            service.cancelActiveBotOrders(PLAYER_ID);

            verify(memberTenSell).cancel(FIXED_NOW);
            verify(memberTenBuy).cancel(FIXED_NOW);
            verify(memberTwentyBuy).cancel(FIXED_NOW);
            verify(memberTenWallet).releaseReserved(501_250L);
            verify(memberTenHolding).releaseReserved(3L);
            verify(memberTwentyWallet).releaseReserved(2_005_000L);

            InOrder assetLocks = inOrder(walletRepository, holdingRepository);
            assetLocks.verify(walletRepository).findWithLockByMemberId(10L);
            assetLocks.verify(holdingRepository).findWithLockByMemberIdAndPlayerId(10L, PLAYER_ID);
            assetLocks.verify(walletRepository).findWithLockByMemberId(20L);
        }

        private Order botOrder(long memberId, OrderSide side, long price, long remainingQuantity, int feeRate) {
            Member member = mock(Member.class);
            when(member.getId()).thenReturn(memberId);

            Order order = mock(Order.class);
            when(order.getMember()).thenReturn(member);
            when(order.getSide()).thenReturn(side);
            when(order.getPrice()).thenReturn(price);
            when(order.getQuantity()).thenReturn(remainingQuantity);
            when(order.getRemainingQuantity()).thenReturn(remainingQuantity);
            when(order.getFeeRateSnapshotBp()).thenReturn(feeRate);
            return order;
        }
    }

    @Nested
    @DisplayName("getMyOrders — 내 주문 목록")
    class GetMyOrders {

        @Test
        @DisplayName("체결 수량 = quantity − remainingQuantity로 환산해 응답한다")
        void mapsOrdersToResponses() {
            // given — 10주 중 4주 남음 → 체결 6주 / 5주 전량 체결 → 체결 5주, 잔량 0
            Order partial = responseOrder(7L, OrderStatus.PARTIALLY_FILLED, 10L, 4L);
            Order filled = responseOrder(8L, OrderStatus.FILLED, 5L, 0L);

            when(orderRepository.findByMemberIdOrderByCreatedAtDesc(MEMBER_ID))
                    .thenReturn(List.of(partial, filled));

            // when
            List<OrderResponse> responses = service.getMyOrders(MEMBER_ID);

            // then — 리포지토리가 준 순서(최신순) 그대로
            assertEquals(2, responses.size());
            assertEquals(expectedResponse(7L, "PARTIALLY_FILLED", 6L, 4L), responses.get(0));
            assertEquals(expectedResponse(8L, "FILLED", 5L, 0L), responses.get(1));
        }
    }

    @Nested
    @DisplayName("getMyOrderById — 내 주문 단건 조회")
    class GetMyOrderById {

        @Test
        @DisplayName("본인 주문이면 체결 수량과 잔량을 환산해 응답한다")
        void mapsOwnedOrderToResponse() {
            Order order = responseOrder(7L, OrderStatus.PARTIALLY_FILLED, 10L, 4L);
            when(orderRepository.findByMemberIdAndId(MEMBER_ID, 7L)).thenReturn(Optional.of(order));

            OrderResponse response = service.getMyOrderById(MEMBER_ID, 7L);

            assertEquals(expectedResponse(7L, "PARTIALLY_FILLED", 6L, 4L), response);
        }

        @Test
        @DisplayName("본인 주문으로 조회되지 않으면 ORDER_NOT_FOUND")
        void rejectsUnknownOrOtherMembersOrder() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.getMyOrderById(MEMBER_ID, 404L));

            assertEquals(ErrorCode.ORDER_NOT_FOUND, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("getOrderById — 관리자 주문 단건 조회")
    class GetOrderById {

        @Test
        @DisplayName("주문이 있으면 체결 수량과 잔량을 환산해 응답한다")
        void mapsOrderToResponse() {
            Order order = responseOrder(8L, OrderStatus.FILLED, 5L, 0L);
            when(orderRepository.findWithPlayerById(8L)).thenReturn(Optional.of(order));

            OrderResponse response = service.getOrderById(8L);

            assertEquals(expectedResponse(8L, "FILLED", 5L, 0L), response);
        }

        @Test
        @DisplayName("없는 주문이면 ORDER_NOT_FOUND")
        void rejectsUnknownOrder() {
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.getOrderById(404L));

            assertEquals(ErrorCode.ORDER_NOT_FOUND, ex.getErrorCode());
        }
    }

    @Nested
    @DisplayName("getAllOrders — 관리자 전체 주문 조회")
    class GetAllOrders {

        @Test
        @DisplayName("모든 주문의 체결 수량과 잔량을 환산해 응답한다")
        void mapsAllOrdersToResponses() {
            Order partial = responseOrder(7L, OrderStatus.PARTIALLY_FILLED, 10L, 4L);
            Order filled = responseOrder(8L, OrderStatus.FILLED, 5L, 0L);
            when(orderRepository.findAllWithPlayerOrderByCreatedAtDesc())
                    .thenReturn(List.of(partial, filled));

            List<OrderResponse> responses = service.getAllOrders();

            assertEquals(2, responses.size());
            assertTrue(responses.contains(expectedResponse(7L, "PARTIALLY_FILLED", 6L, 4L)));
            assertTrue(responses.contains(expectedResponse(8L, "FILLED", 5L, 0L)));
        }
    }

    /** 주문 내역 응답으로 변환될 주문 mock — 응답에 실리는 선수·방향·지정가·접수 시각까지 채운다. */
    private Order responseOrder(long id, OrderStatus status, long quantity, long remainingQuantity) {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getName()).thenReturn(PLAYER_NAME);

        Order order = mock(Order.class);
        when(order.getId()).thenReturn(id);
        when(order.getPlayer()).thenReturn(player);
        when(order.getSide()).thenReturn(OrderSide.BUY);
        when(order.getPrice()).thenReturn(1_100L);
        when(order.getStatus()).thenReturn(status);
        when(order.getQuantity()).thenReturn(quantity);
        when(order.getRemainingQuantity()).thenReturn(remainingQuantity);
        when(order.getCreatedAt()).thenReturn(FIXED_NOW);
        return order;
    }

    /** {@link #responseOrder}로 만든 주문이 변환되어야 할 응답 — 원래 수량 = 체결 + 잔량. */
    private OrderResponse expectedResponse(
            long orderId, String status, long filledQuantity, long remainingQuantity) {
        return new OrderResponse(
                orderId,
                PLAYER_ID,
                PLAYER_NAME,
                "BUY",
                1_100L,
                filledQuantity + remainingQuantity,
                status,
                filledQuantity,
                remainingQuantity,
                FIXED_NOW
        );
    }
}
