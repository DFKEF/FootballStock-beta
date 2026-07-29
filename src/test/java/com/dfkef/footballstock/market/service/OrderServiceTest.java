package com.dfkef.footballstock.market.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * {@link OrderService} — 접수·매칭 단일 트랜잭션 (§6.2, D21), 예약 규칙 (§4.1), 취소.
 * <p>
 * <b>픽스처 제약:</b> 엔티티는 전부 mock(getter 스텁)이다. {@code Wallet}·{@code Holding}에
 * 상태 변경 메서드가 아직 없어(DOMAIN-MODEL-MAP §3.3) 예약의 <b>결과 상태</b>
 * (balance→lockedBalance 이동량)는 단언할 수 없고, 예약 가능/불가의 경계(잔액 검증)와
 * 절차 위임(검증·저장·매칭 호출)만 단언한다.
 * <p>
 * <b>기준가 가정:</b> 현재 OrderService에는 TradeRepository가 없어서 "직전 체결가"를
 * 조회할 수 없다 — 기준가는 상장가뿐이다. 직전 체결가 폴백을 구현하며 TradeRepository를
 * 주입하면 생성자가 바뀌므로 이 파일의 생성 코드도 함께 갱신할 것.
 * <p>
 * <b>수수료율 가정:</b> 예약액 = 가격 × 수량 × (1 + 수수료율) (§4.1). 수수료율 스냅샷의
 * 원천(MarketConfigService, D22)이 아직 미주입이라 §3.5 초기값 25bp(0.25%)를 가정했다.
 * MarketConfigService 주입 후에는 mock 스텁으로 25를 돌려주게 바꿀 것.
 *
 * <h2>의존성·엔티티 메서드 확정 후 추가할 케이스</h2>
 * <ol>
 *   <li><b>SELL 접수 — 보유 예약 (HoldingRepository 미주입):</b> 매도 수량만큼
 *       quantity→lockedQuantity 예약, 보유 부족(가용 quantity < 주문 수량)이면
 *       INSUFFICIENT_HOLDING 거절. 경계: 가용 10주에 매도 10주 접수는 허용, 11주는 거절.</li>
 *   <li><b>feeRateSnapshotBp 스냅샷 (D22):</b> MarketConfigService가 25를 주면 INSERT된
 *       주문의 feeRateSnapshotBp == 25. 접수 후 설정이 30으로 바뀌어도 기존 주문은 25 유지.</li>
 *   <li><b>기준가 = 직전 체결가 폴백:</b> 체결 이력이 있으면 validatePriceBand의 두 번째
 *       인자가 최근 Trade.price, 없으면 상장가 (D16).</li>
 *   <li><b>SUSPENDED 종목 신규 주문 거절 / 취소는 허용:</b> Player.status 검증은 프로덕션
 *       미구현("아직 미구현", DOMAIN-MODEL-MAP §4·§5.1)이고 전용 ErrorCode도 없다.</li>
 *   <li><b>취소 시 잔량만 예약 해제:</b> 10주 중 4주 체결된 BUY 취소 →
 *       잔량 6주 몫 예약만 해제(6 × 가격 × 1.0025 unit). 상태 확인은 Wallet 상태 변경
 *       메서드가 생겨야 단언 가능.</li>
 *   <li><b>자기교차 위임:</b> validateSelfCross 시그니처 확정 후, 접수 경로가 자기 활성
 *       반대 주문을 조회해 넘기는지 verify.</li>
 * </ol>
 */
@Disabled("4단계: 주문 접수·취소·조회 서비스 구현 후 활성화")
class OrderServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-07-22T10:00:00Z");
    private static final long MEMBER_ID = 10L;
    private static final long PLAYER_ID = 1L;

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final MatchingEngine matchingEngine = mock(MatchingEngine.class);
    private final OrderValidator orderValidator = mock(OrderValidator.class);
    private final Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);

    private final OrderService service = new OrderService(
            playerRepository, orderRepository, walletRepository, matchingEngine, orderValidator, clock);

    /** 상장가 1,000pt LISTED 종목을 락 조회 경로(findWithLockById, D21)로 스텁한다. */
    private Player listedPlayer() {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);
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
            walletWithBalance(11_027_499L);
            OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.BUY, 1_100L, 10L);

            // when & then — 대금(11,000,000)만 검사하는 구현이면 여기서 초록이 나와버린다.
            // 수수료 포함 예약이 명세다.
            BusinessException ex = assertThrows(BusinessException.class,
                    () -> service.placeOrder(MEMBER_ID, request));
            assertEquals(ErrorCode.INSUFFICIENT_BALANCE, ex.getErrorCode());
            verify(orderRepository, never()).save(any());
        }

        @Test
        @DisplayName("정상 접수: 잔액이 정확히 예약 필요액이면 접수 — NEW로 INSERT, 밴드 검증 위임, 매칭 호출")
        void acceptsWhenBalanceExactlyCoversReservation() {
            // given — 예약 필요액과 정확히 같은 잔액 11,027,500 unit (경계의 통과 쪽)
            listedPlayer();
            walletWithBalance(11_027_500L);

            // save는 id가 채워진 영속 인스턴스를 돌려준다(JPA 관례) — 서비스는 반환
            // 인스턴스를 써야 한다. 원본 인스턴스의 id는 null이라 응답을 못 만든다.
            Order persisted = mock(Order.class);
            when(persisted.getId()).thenReturn(7L);
            when(persisted.getStatus()).thenReturn(OrderStatus.NEW);
            when(persisted.getQuantity()).thenReturn(10L);
            when(persisted.getRemainingQuantity()).thenReturn(10L);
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
            assertEquals(FIXED_NOW, inserted.getCreatedAt());

            // then ③ 접수와 매칭은 한 흐름 (D21) — 매칭이 반드시 호출된다
            verify(matchingEngine).match(any(Order.class));

            // then ④ 응답 — 체결 0건이므로 잔량 전량, 체결 수량 0
            assertEquals(7L, response.orderId());
            assertEquals("NEW", response.status());
            assertEquals(0L, response.filledQuantity());
            assertEquals(10L, response.remainingQuantity());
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
            when(orderRepository.findById(7L)).thenReturn(Optional.of(order));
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
            orderOwnedBy(MEMBER_ID, OrderStatus.PARTIALLY_FILLED, 6L);
            walletWithBalance(0L);

            assertDoesNotThrow(() -> service.cancelOrder(MEMBER_ID, 7L));
        }
    }

    @Nested
    @DisplayName("getMyOrders — 내 주문 목록")
    class GetMyOrders {

        @Test
        @DisplayName("체결 수량 = quantity − remainingQuantity로 환산해 응답한다")
        void mapsOrdersToResponses() {
            // given — 10주 중 4주 남음 → 체결 6주 / 5주 전량 체결 → 체결 5주, 잔량 0
            Order partial = mock(Order.class);
            when(partial.getId()).thenReturn(7L);
            when(partial.getStatus()).thenReturn(OrderStatus.PARTIALLY_FILLED);
            when(partial.getQuantity()).thenReturn(10L);
            when(partial.getRemainingQuantity()).thenReturn(4L);

            Order filled = mock(Order.class);
            when(filled.getId()).thenReturn(8L);
            when(filled.getStatus()).thenReturn(OrderStatus.FILLED);
            when(filled.getQuantity()).thenReturn(5L);
            when(filled.getRemainingQuantity()).thenReturn(0L);

            when(orderRepository.findByMemberIdOrderByCreatedAtDesc(MEMBER_ID))
                    .thenReturn(List.of(partial, filled));

            // when
            List<OrderResponse> responses = service.getMyOrders(MEMBER_ID);

            // then — 리포지토리가 준 순서(최신순) 그대로
            assertEquals(2, responses.size());
            assertEquals(new OrderResponse(7L, "PARTIALLY_FILLED", 6L, 4L), responses.get(0));
            assertEquals(new OrderResponse(8L, "FILLED", 5L, 0L), responses.get(1));
        }
    }
}
