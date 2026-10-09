package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.domain.OrderEventPolicy;
import com.dfkef.footballstock.market.dto.OrderExecutionData.OrderValidationResult;
import com.dfkef.footballstock.market.dto.OrderExecutionData.OrderSubmissionStarted;
import com.dfkef.footballstock.market.dto.OrderExecutionData.OrderBookChanged;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderModifyRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 주문 접수·체결·취소 — 4단계 거래 경로의 조립 서비스 (§11 AI 협업 경계).
 * <p>
 * 접수와 매칭은 하나의 트랜잭션이다 (D21) — 분리하면 가격-시간 우선이 깨진다.
 * 봇도 사용자와 같은 주문 서비스를 호출한다 — 봇 전용 체결 경로는 만들지 않는다 (D9).
 * 외부 명령은 선수 락을 잡은 뒤 검증·예약·매칭·취소를 공유 코어 {@link OrderExecutor}에 맡긴다.
 * 주문 전·후와 취소 후의 알림은 동기 이벤트이며, 수신부의 실패도 같은 명령을 롤백한다.
 * <p><b>왜 이벤트로 알리나</b>
 * <ul>
 *   <li>수량 기반 MM 호가는 사용자 주문 직전과 주문·취소 직후마다 다시 맞춰야 한다.</li>
 *   <li>그런데 이 서비스가 봇 쪽 클래스를 직접 부르면 서로를 부르는 고리가 생긴다.
 *       봇 쪽({@code BotOrderService}·{@code MarketMakerOrderManager})도 주문을 내려고 이 서비스를 부르기 때문이다.</li>
 *   <li>그래서 이 서비스는 봇을 모른 채 아래 두 사실만 알린다.</li>
 * </ul>
 * <p><b>보내는 이벤트</b>
 * <ul>
 *   <li>{@code OrderSubmissionStarted}: 새 주문의 검증·예약 직전에 보낸다. 받는 쪽은 MM 호가를 먼저 최신으로 맞춘다.</li>
 *   <li>{@code OrderBookChanged}: 접수·매칭이나 취소·예약 해제가 끝난 직후에 보낸다. 받는 쪽은 바뀐 호가창에 MM 호가를 맞춘다.</li>
 * </ul>
 * <p><b>받는 쪽에서 알아 둘 것</b>
 * <ul>
 *   <li>받는 곳은 {@code BotOrderService}의 두 리스너다.</li>
 *   <li>같은 스레드·같은 트랜잭션에서 바로 실행된다. 그래서 리스너가 실패하면 주문 명령도 함께 롤백된다.</li>
 *   <li>봇 쪽 경로는 앞뒤 MM 갱신을 스스로 하므로 {@link OrderEventPolicy#SUPPRESS}로 알림을 끄고 부른다.
 *       끄지 않으면 MM 갱신이 MM 갱신을 다시 부른다.</li>
 * </ul>
 * <p><b>호출하는 곳</b>
 * <ul>
 *   <li>{@code OrderController}: 사용자 주문·수정·취소·조회</li>
 *   <li>{@code BotEngine}: 기존 일반 봇·MM 주문</li>
 *   <li>{@code BotOrderService}·{@code MarketMakerOrderManager}·{@code ValueTradingCycleService}: 봇 주문·취소(알림 끔)</li>
 * </ul>
 * <p><b>락 순서</b>: 선수 행 → 주문 행 → 지갑·보유 행(여러 회원이면 회원 ID 오름차순).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class OrderService {

    private final PlayerRepository playerRepository;
    private final OrderRepository orderRepository;
    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    private final OrderExecutor orderExecutor;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * 지정가 주문을 접수하고 즉시 매칭을 시도한다.
     * <p>
     * §6.2 접수+체결 단일 트랜잭션 절차 — 아래 순서가 곧 명세다:
     * <ol>
     *   <li>{@code @Transactional}
     *   <li>player 행 {@code FOR UPDATE} — 종목 직렬화 (D21/D39)
     *   <li>{@link PlayerStatus#LISTED} 검사 — 중단 종목은 신규 주문만 거절하고 취소는 허용
     *   <li>검증: 가격 밴드 ±30%(기준가 = 직전 체결가 또는 상장가), 자기교차, 수량
     *   <li>본인 wallet(BUY: 가격×수량×(1+수수료율) 예약) / holding(SELL: 수량 예약) 잠금
     *       — 부족하면 예외를 던져 롤백
     *   <li>주문 INSERT ({@code status=NEW}, {@code feeRateSnapshotBp} 스냅샷,
     *       {@code createdAt}은 주입된 {@link Clock} 경유)
     *   <li>{@link MatchingEngine#match}로 체결 루프 실행
     *   <li>잔량이 남으면 그대로 호가장에 대기
     * </ol>
     * 커밋 후 WebSocket 발행은 {@code afterCommit}(트랜잭션 밖, Week 4)에서 처리한다.
     * <p><b>목록에 없는 것</b>
     * <ul>
     *   <li>봇 회원이면 종목 봇 강도가 {@code OFF}일 때 {@code BOT_TRADING_DISABLED}로 거절한다.</li>
     *   <li>매수 예약액은 주문가 × 수량(unit)에 올림 수수료를 더한 값이다.</li>
     *   <li>알림을 켜고({@code PUBLISH}) 접수하므로 MM 호가가 주문 전·후로 갱신된다.</li>
     * </ul>
     * <p><b>호출하는 곳</b>
     * <ul>
     *   <li>{@code OrderController.placeOrder}: 사용자 주문</li>
     *   <li>{@code BotEngine.tick}: 기존 일반 봇 경로</li>
     * </ul>
     * {@link #modifyOrder}도 같은 내부 경로로 재접수한다.
     *
     * @param memberId 주문자 회원 ID
     * @param request  종목·방향·가격·수량
     * @return 접수 결과(주문 ID·체결 상태)
     */
    @Transactional
    public OrderResponse placeOrder(long memberId, OrderRequest request) {
        return placeOrder(memberId, request, false, OrderEventPolicy.PUBLISH, order -> {}, null);
    }

    /**
     * 공통 지정가 경로로 접수하고, 저장된 주문을 매칭 전에 호출부의 근거와 연결한다.
     * <p>
     * 연결 실패 시 주문·예약·매칭도 같은 트랜잭션에서 롤백된다.
     * 호출부가 호가 갱신을 이미 관리하면 SUPPRESS를 사용한다.
     * <p><b>왜 매칭 전에 연결하나</b>
     * <ul>
     *   <li>매칭 안에서 바로 체결·정산이 일어난다.</li>
     *   <li>정산이 "이 주문이 어느 근거·회차의 것인지"를 읽으려면 연결 행이 먼저 있어야 한다.</li>
     * </ul>
     * <p><b>호출하는 곳</b>(모두 SUPPRESS)
     * <ul>
     *   <li>{@code BotOrderService.submitBotSignal}: 근거를 연결하고, 접수 검사에서 정한 수수료율을 넘긴다.</li>
     *   <li>{@code ValueTradingCycleService.submit}: 회차를 연결한다.</li>
     *   <li>{@code MarketMakerOrderManager.submitLevels}: 연결할 것이 없다.</li>
     * </ul>
     *
     * @param notificationMode 명령 전·후 동기 이벤트 발행 여부
     * @param beforeMatch 주문 저장 직후·매칭 직전에 실행할 연결 작업
     * @param admittedFeeRateBp 접수 검사에서 확정한 수수료율(BP). null이면 현재 설정값
     */
    @Transactional
    public OrderResponse placeOrder(long memberId, OrderRequest request,
                                    OrderEventPolicy notificationMode,
                                    Consumer<Order> beforeMatch, Integer admittedFeeRateBp) {
        return placeOrder(memberId, request, false, notificationMode, beforeMatch, admittedFeeRateBp);
    }

    /**
     * MM 주문은 선수 락 안에서 체결 가능한 상대 주문이 있으면 접수 전에 전량 보류한다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(가격표 상태가 없는 종목의 기존 MM {@code evaluate(ctx)} 주문).
     * 수량 기반 MM은 post-only를 쓰지 않는다(BOT-DESIGN §7.2).
     *
     * @return 접수된 주문. 보류했으면 빈 값
     */
    @Transactional
    public Optional<OrderResponse> placePostOnlyOrder(long memberId, OrderRequest request) {
        return Optional.ofNullable(placeOrder(memberId, request, true, OrderEventPolicy.PUBLISH, order -> {}, null));
    }

    /**
     * 공개 접수와 수정이 모이는 경로. 선수 락 → 거래 상태 확인 → 사전 알림 → 예약·저장·연결·매칭 → 사후 알림.
     *
     * @param postOnly 참이면 체결 가능한 상대가 있을 때 접수하지 않는다
     * @param beforeMatch 주문 저장 직후·매칭 전에 실행할 연결 작업
     * @param admittedFeeRateBp 확정한 수수료율(BP). null이면 현재 설정값
     * @return 접수된 주문 응답. post-only로 보류했으면 null
     */
    private OrderResponse placeOrder(long memberId, OrderRequest request, boolean postOnly,
                                     OrderEventPolicy notificationMode,
                                     Consumer<Order> beforeMatch, Integer admittedFeeRateBp) {
        Player player = playerRepository.findWithLockById(request.playerId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        if (player.getStatus() != PlayerStatus.LISTED) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_LISTED);
        }

        // 검증·예약 전에 같은 트랜잭션의 수신부에 주문 시작을 알린다.
        if (notificationMode == OrderEventPolicy.PUBLISH) {
            eventPublisher.publishEvent(new OrderSubmissionStarted(player.getId(), memberId));
        }

        // 검증 → 예약 → 저장 → 근거 연결 → 매칭은 공유 코어가 한다.
        Order order = orderExecutor.submit(player, memberId, request, postOnly, beforeMatch, admittedFeeRateBp);
        if (order == null) return null;

        // 접수·매칭이 끝난 호가창 변경을 같은 트랜잭션에서 알린다.
        if (notificationMode == OrderEventPolicy.PUBLISH) {
            eventPublisher.publishEvent(new OrderBookChanged(player.getId()));
        }
        return toOrderResponse(order);
    }

    /**
     * 기존 트랜잭션에서 선수 락 아래 고정 예산으로 접수 가능 여부만 확인한다.
     * 예약 자산을 변경하지 않으며 정상 거절은 {@code OrderValidationResult}의 거절 사유로 반환한다.
     * <p><b>왜 새 트랜잭션을 열지 않나</b>({@code MANDATORY})
     * <ul>
     *   <li>검사에서 잡은 지갑·보유 락을 같은 트랜잭션의 실제 접수까지 유지해야 한다.</li>
     *   <li>그래야 검사와 접수 사이에 자산이 바뀌지 않는다.</li>
     * </ul>
     * <p>거래 중이 아닌 종목은 정상 거절이 아니라 예외다.
     * <p><b>호출하는 곳</b>: {@code BotOrderService.submitBotSignal}(공통 접수 코어).
     *
     * @param fixedBudgetUnit 고정 매수 예산(unit)
     * @return 이번 접수에 쓸 수수료율과 거절 사유(통과면 {@code null})
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public OrderValidationResult checkOrderSubmission(long memberId, OrderRequest request, long fixedBudgetUnit) {
        Player player = playerRepository.findWithLockById(request.playerId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        if (player.getStatus() != PlayerStatus.LISTED) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_LISTED);
        }
        return orderExecutor.checkOrderSubmission(player, memberId, request, fixedBudgetUnit);
    }

    /**
     * 기존 트랜잭션의 선수 락 아래 최신 기준가(pt)를 조회한다. 체결이 없으면 상장가다.
     * 기준가는 주문 가격 밴드의 중심이다.
     * <p><b>호출하는 곳</b>: {@code BotOrderService.evaluateBotDecision}. 틱이 시작된 뒤에 난 체결까지 반영한 기준가가 필요하다.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long referencePrice(long playerId) {
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        return orderExecutor.referencePrice(player);
    }

    /** 기존 선수 락 아래 최신 공통 접수 가격 범위(pt)를 조회한다. 가격 선택과 접수 검증이 같은 규칙을 쓴다. 호출: {@code BotOrderService.prepareNewSignals}. */
    @Transactional(propagation = Propagation.MANDATORY)
    public OrderValidator.PriceBand priceBand(long playerId) {
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        return orderExecutor.priceBand(player);
    }

    /**
     * 기존 주문을 취소하고 요청 내용으로 새 주문을 접수한다.
     * <p>
     * 가격·수량을 제자리에서 바꾸면 기존 주문의 가격-시간 우선순위를 유지하게 되므로
     * 수정은 취소 후 재접수로 처리한다. 두 작업은 한 트랜잭션에서 실행되어 새 주문 접수가
     * 실패하면 기존 주문 취소와 예약 해제도 함께 롤백된다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderController.modifyOrder}({@code PATCH /api/orders/{id}}).
     * 선수 락을 잡은 상태로 {@link #placeOrder}를 부르며, 같은 트랜잭션이라 이미 잡은 선수 락을 그대로 쓴다.
     *
     * @param memberId 수정을 요청한 회원 ID
     * @param orderId 취소할 기존 주문 ID
     * @param request 새 가격·수량
     * @return 새 주문의 접수 결과
     */
    @Transactional
    public OrderResponse modifyOrder(long memberId, long orderId, OrderModifyRequest request) {
        long playerId = orderRepository.findPlayerIdByOrderId(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        Order previousOrder = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        verifyOrderOwner(previousOrder, memberId);

        OrderRequest replacementRequest = new OrderRequest(
                playerId,
                previousOrder.getSide(),
                request.price(),
                request.quantity()
        );

        orderExecutor.cancel(previousOrder);
        return placeOrder(memberId, replacementRequest, false, OrderEventPolicy.PUBLISH, order -> {}, null);
    }

    /**
     * 주문을 취소한다.
     * <p>
     * 체결과 같은 player 락을 잡는다 (D21 — 매칭 중인 주문의 취소 경합을 차단).
     * 순서: player 락 → 주문 조회(본인 것·활성 상태 검증) → 잔량을 CANCELLED로 → 예약 해제.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderController.cancelOrder}({@code DELETE /api/orders/{id}}).
     *
     * @param memberId 취소를 요청한 회원 ID (본인 주문인지 검증에 사용)
     * @param orderId  취소할 주문 ID
     */
    @Transactional
    public void cancelOrder(long memberId, long orderId) {
        cancelOrder(memberId, orderId, OrderEventPolicy.PUBLISH);
    }

    /**
     * 단건 취소의 공통 경로. 선수 락 → 주문 락·소유자 확인 → 예약 해제 → 사후 알림.
     * 호출부가 이미 호가 갱신을 관리하면 SUPPRESS로 중복 호출을 막는다.
     * <p><b>호출하는 곳</b>
     * <ul>
     *   <li>{@link #cancelOrder(long, long)}: 사용자 취소. PUBLISH</li>
     *   <li>{@code MarketMakerOrderManager}: 계획에 없는 MM 주문, OFF 정지. SUPPRESS</li>
     *   <li>{@code ValueTradingCycleService}: 회차 주문 정리. SUPPRESS</li>
     *   <li>{@code BotOrderService}: 관리 전환 때 옛 주문, 만료 주문. SUPPRESS</li>
     * </ul>
     *
     * @param notificationMode 취소 뒤 {@code OrderBookChanged} 발행 여부
     */
    @Transactional
    public void cancelOrder(long memberId, long orderId, OrderEventPolicy notificationMode) {
        long playerId = orderRepository.findPlayerIdByOrderId(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        Order order = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        verifyOrderOwner(order, memberId);
        orderExecutor.cancel(order);
        log.info("Member order cancelled. memberId={}, orderId={}, playerId={}", memberId, orderId, playerId);

        // 예약 해제가 끝난 호가창 변경을 같은 트랜잭션에서 알린다.
        if (notificationMode == OrderEventPolicy.PUBLISH) {
            eventPublisher.publishEvent(new OrderBookChanged(playerId));
        }
    }


    /** 다른 회원의 주문이면 존재를 드러내지 않도록 {@code ORDER_NOT_FOUND}로 거절한다. 호출: {@link #cancelOrder}, {@link #modifyOrder}. */
    private void verifyOrderOwner(Order order, long memberId) {
        if (order.getMember().getId() != memberId) {
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
        }
    }

    /**
     * 회원·종목의 활성 주문을 한 트랜잭션에서 취소하고 예약을 해제한다. 취소 뒤 알림을 켠다(PUBLISH).
     * <p><b>호출하는 곳</b>: 운영 코드에는 없다. 봇 정리 경로는 알림을 끄는 인자 3개짜리를 {@code BotOrderService}에서 부른다.
     */
    @Transactional
    public void cancelActiveOrders(long memberId, long playerId) {
        cancelActiveOrders(memberId, playerId, OrderEventPolicy.PUBLISH);
    }

    /**
     * 회원·종목의 활성 주문을 모두 잠근 뒤 방향별 예약을 합산해 해제한다.
     * 봇 근거 종료나 전략 판단은 호출부가 담당한다.
     * <p><b>호출하는 곳</b>: {@code BotOrderService.cancelActiveOrders}. OFF·은퇴·기존 일반 봇의 선취소에서 SUPPRESS로 부른다.
     */
    @Transactional
    public void cancelActiveOrders(long memberId, long playerId, OrderEventPolicy notificationMode) {
        // 선수 락 → 이 회원·종목의 활성 주문 잠금 순서로 잡는다.
        playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        List<Order> activeOrderList = orderRepository
                .findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                        memberId, playerId, List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED));

        cancelOrders(playerId, activeOrderList, notificationMode);
    }

    /**
     * 선택한 주문을 소유자·종목 확인 후 회원 ID 순으로 잠그고, 활성 잔량만 취소한다.
     * <p>
     * 누락·다른 소유자·다른 종목은 ORDER_NOT_FOUND다. 이미 끝난 주문은 건너뛴다.
     * 모든 주문을 확인한 뒤 취소·예약 해제를 실행하고 사후 알림은 한 번만 발행한다.
     * <p><b>왜 확인을 먼저 다 끝내나</b>
     * <ul>
     *   <li>주문 행을 모두 잠그고 확인한 뒤에야 지갑·보유 행을 잠근다. 클래스에 적은 락 순서(주문 행 → 지갑·보유 행)를 지키기 위해서다.</li>
     *   <li>확인에서 하나라도 걸리면 아무것도 바꾸지 않은 채 예외로 끝난다.</li>
     * </ul>
     * <p><b>호출하는 곳</b>
     * <ul>
     *   <li>{@code BotOrderService.applyBotDecision}: 전략이 지목한 주문</li>
     *   <li>{@code BotOrderService.cancelActiveBotOrders}: 강도 전환</li>
     * </ul>
     *
     * @param orderIdsByMemberId 회원별로 취소할 주문 ID 목록
     */
    @Transactional
    public void cancelOrders(long playerId, Map<Long, List<Long>> orderIdsByMemberId,
                             OrderEventPolicy notificationMode) {
        /*
            1단계: 선수 락을 잡고, 주문 ID마다 소유자를 하나로 정리한다.
                  같은 주문 ID가 서로 다른 회원 아래 들어 있으면 거절한다
         */
        playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        Map<Long, Long> ownerByOrderId = new TreeMap<>();
        orderIdsByMemberId.forEach((memberId, orderIds) -> orderIds.forEach(orderId -> {
            Long previousOwner = ownerByOrderId.putIfAbsent(orderId, memberId);
            if (previousOwner != null && !previousOwner.equals(memberId)) {
                throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
            }
        }));

        if (ownerByOrderId.isEmpty()) return;

        /*
            2단계: 주문을 회원 ID 순으로 모두 잠그고, 누락·다른 소유자·다른 종목이 없는지 확인한다
         */
        List<Order> selectedOrderList = orderRepository.findWithLockByIdInOrderByMemberIdAscCreatedAtAscIdAsc(
                List.copyOf(ownerByOrderId.keySet()));

        if (selectedOrderList.size() != ownerByOrderId.size()) {
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
        }

        for (Order order : selectedOrderList) {
            verifyOrderOwner(order, ownerByOrderId.get(order.getId()));
            if (order.getPlayer().getId() != playerId) {
                throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
            }
        }

        /*
            3단계: 이미 끝난 주문은 건너뛰고, 활성 주문만 한 번에 취소한다
         */
        List<Order> activeOrderList = selectedOrderList.stream()
                .filter(order -> order.getStatus() == OrderStatus.NEW || order.getStatus() == OrderStatus.PARTIALLY_FILLED)
                .toList();

        cancelOrders(playerId, activeOrderList, notificationMode);
    }

    /**
     * 이미 잠근 활성 주문들의 남은 수량을 한꺼번에 취소하고, 묶여 있던 예약을 회원별로 한 번씩 푼다.
     * <p><b>왜 한꺼번에 하나</b>
     * <ul>
     *   <li>단건 취소({@code OrderExecutor.cancel})를 반복하면 주문 하나마다 지갑·보유 행을 잠근다.
     *       그러면 같은 회원의 지갑을 여러 번 잠그고, 잠그는 순서도 주문 순서를 따라가게 된다.</li>
     *   <li>여기서는 지갑·보유 행을 마지막에 회원 ID 오름차순으로 한 번씩만 잠근다. 클래스에 적은 락 순서를 그대로 지킨다.</li>
     * </ul>
     * <p><b>흐름</b>
     * <ol>
     *   <li>모든 주문을 같은 시각으로 취소하고, 회원별 매수 예약 금액·매도 예약 수량을 더해 둔다.</li>
     *   <li>회원 ID 오름차순으로 지갑·보유 행을 잠그고, 더해 둔 예약을 한 번씩 해제한다.</li>
     *   <li>{@code PUBLISH}면 {@code OrderBookChanged}를 한 번 보낸다.</li>
     * </ol>
     * <p><b>호출하는 곳</b>
     * <ul>
     *   <li>인자 3개짜리 {@code cancelActiveOrders}: 회원·종목의 활성 주문을 잠근 뒤</li>
     *   <li>공개 {@code cancelOrders}: 소유자·종목 확인이 끝난 뒤</li>
     * </ul>
     */
    private void cancelOrders(long playerId, List<Order> activeOrderList, OrderEventPolicy notificationMode) {
        if (activeOrderList.isEmpty()) return;

        /*
            1단계: 모든 주문에 같은 시각으로 취소를 반영하고, 회원별 예약 해제량을 합산한다
         */
        Instant now = clock.instant();
        Map<Long, Long> buyReservationByMemberId = new TreeMap<>();
        Map<Long, Long> sellReservationByMemberId = new TreeMap<>();

        for (Order order : activeOrderList) {
            long memberId = order.getMember().getId();
            order.cancel(now);

            if (order.getSide() == OrderSide.BUY) {
                buyReservationByMemberId.merge(
                        memberId,
                        orderExecutor.remainingBuyReservationUnit(order),
                        Math::addExact
                );
            } else {
                sellReservationByMemberId.merge(
                        memberId,
                        order.getRemainingQuantity(),
                        Math::addExact
                );
            }
        }

        /*
            2단계: 회원 ID 오름차순으로 지갑·보유 행을 잠그고 합산한 예약을 한 번씩 해제한다
         */
        TreeSet<Long> memberIdSet = new TreeSet<>();
        memberIdSet.addAll(buyReservationByMemberId.keySet());
        memberIdSet.addAll(sellReservationByMemberId.keySet());
        for (long memberId : memberIdSet) {
            long buyReservationUnit = buyReservationByMemberId.getOrDefault(memberId, 0L);
            long sellReservationQuantity = sellReservationByMemberId.getOrDefault(memberId, 0L);

            if (buyReservationUnit > 0L) {
                Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                        .orElseThrow(() -> new IllegalStateException(
                                "wallet not found. memberId=" + memberId
                        ));
                wallet.releaseReserved(buyReservationUnit);
            }

            if (sellReservationQuantity > 0L) {
                Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(memberId, playerId)
                        .orElseThrow(() -> new IllegalStateException(
                                "holding not found. memberId=" + memberId + " playerId=" + playerId
                        ));
                holding.releaseReserved(sellReservationQuantity);
            }
        }
        log.debug("Active orders cancelled. playerId={}, orderCount={}, memberCount={}",
                playerId, activeOrderList.size(), memberIdSet.size());

        /*
            3단계: 알림이 켜져 있으면 바뀐 호가창을 한 번만 알린다
         */
        if (notificationMode == OrderEventPolicy.PUBLISH) {
            eventPublisher.publishEvent(new OrderBookChanged(playerId));
        }
    }

    /**
     * 내 주문 목록을 조회한다. 조회 전용이라 락이 불필요하다.
     * <p>
     * 현재 운영 코드에서 부르는 곳은 없다(테스트만). API는 상태 조건을 받는 {@link #getMyOrders(long, List)}를 쓴다.
     *
     * @param memberId 조회할 회원 ID
     * @return 해당 회원의 주문 목록
     */
    @Transactional(readOnly = true)
    public List<OrderResponse> getMyOrders(long memberId) {
        return getMyOrders(memberId, List.of());
    }

    /**
     * 내 주문 중 지정한 상태에 해당하는 주문을 최근 생성 순으로 조회한다.
     * <p>
     * 상태 목록이 비어 있으면 모든 주문을 조회한다. 미체결 주문은
     * {@code NEW}와 {@code PARTIALLY_FILLED}를 함께 넘겨 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderController.getMyOrders}({@code GET /api/orders/my}).
     *
     * @param memberId 조회할 회원 ID
     * @param statusList 조회할 상태 목록. {@code null} 또는 빈 목록이면 전체 조회
     * @return 조건에 해당하는 회원 주문 목록
     */
    @Transactional(readOnly = true)
    public List<OrderResponse> getMyOrders(long memberId, List<OrderStatus> statusList) {
        List<Order> orderList = statusList == null || statusList.isEmpty()
                ? orderRepository.findByMemberIdOrderByCreatedAtDesc(memberId)
                : orderRepository.findByMemberIdAndStatusInOrderByCreatedAtDesc(
                        memberId,
                        statusList
                );

        // 선수 메타데이터까지 같은 응답으로 변환해 주문 화면의 추가 조회를 없앤다.
        return orderList.stream()
                .map(this::toOrderResponse)
                .toList();
    }

    /**
     * 내 주문 한 건을 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderController.getOrder}(관리자가 아닐 때).
     *
     * @param memberId 조회할 회원 ID
     * @param orderId 조회할 주문 ID
     * @return 체결 수량과 잔량을 포함한 주문 정보
     * @throws BusinessException 주문이 없거나 다른 회원의 주문이면 {@code ORDER_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public OrderResponse getMyOrderById(long memberId, long orderId) {
        Order order = orderRepository.findByMemberIdAndId(memberId, orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        return toOrderResponse(order);
    }

    /*
        관리자
     */

    /**
     * 관리자가 주문 한 건을 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderController.getOrder}(관리자일 때).
     *
     * @param orderId 조회할 주문 ID
     * @return 체결 수량과 잔량을 포함한 주문 정보
     * @throws BusinessException 주문이 없으면 {@code ORDER_NOT_FOUND}
     */
    @Transactional(readOnly = true)
    public OrderResponse getOrderById(long orderId) {
        Order order = orderRepository.findWithPlayerById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        return toOrderResponse(order);
    }

    /**
     * 관리자가 모든 주문을 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderController.getAllOrders}({@code GET /api/orders}, 관리자 전용).
     *
     * @return 전체 주문 목록
     */
    @Transactional(readOnly = true)
    public List<OrderResponse> getAllOrders() {
        List<Order> orderList = orderRepository.findAllWithPlayerOrderByCreatedAtDesc();

        return orderList.stream()
                .map(this::toOrderResponse)
                .toList();
    }

    /** 주문 엔티티를 주문 내역 화면의 단일 응답 계약으로 변환한다. */
    private OrderResponse toOrderResponse(Order order) {
        Player player = order.getPlayer();
        return new OrderResponse(
                order.getId(),
                player.getId(),
                player.getName(),
                order.getSide().name(),
                order.getPrice(),
                order.getQuantity(),
                order.getStatus().name(),
                order.getQuantity() - order.getRemainingQuantity(),
                order.getRemainingQuantity(),
                order.getCreatedAt(),
                order.getMember().getId(),
                order.getMember().getNickname(),
                order.getFeeRateSnapshotBp()
        );
    }
}
