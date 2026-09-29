package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.domain.ValueTradingCycleOrder;
import com.dfkef.footballstock.bot.repository.ValueTradingCycleOrderRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 주문 접수·체결·취소 — 4단계 거래 경로의 조립 서비스 (§11 AI 협업 경계).
 * <p>
 * 접수와 매칭은 하나의 트랜잭션이다 (D21) — 분리하면 가격-시간 우선이 깨진다.
 * 봇({@code BotEngine})도 정확히 이 서비스를 호출한다 — 봇 전용 경로는 만들지 않는다 (D9).
 * <p>
 * 외부 명령은 선수 락을 잡은 뒤 검증·예약·매칭·취소를 공유 코어 {@link OrderExecutor}에 맡기고,
 * 같은 락 안에서 {@link MarketMakerStrategy}로 수량 기반 MM 호가를 맞춘다(주문은 명령 전·후, 취소는 후).
 * 새 MM 상태가 없는 종목에서는 정합화가 아무것도 하지 않는다.
 * <p>
 * <b>호출하는 곳</b> — {@code OrderController}(사용자), {@code BotEngine}(틱마다 취소 후 주문),
 * {@code BotOrderTtlSweeper}(오래된 봇 주문 취소), {@code ListingService.changeBotIntensity}(종목 봇 주문 일괄 취소).
 * <p>
 * <b>락 순서</b> — 선수 행 → 주문 행 → 지갑·보유 행(여러 회원이면 회원 ID 오름차순). 체결과 취소가 같은 순서를 지켜 교착을 피한다(D21).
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
    private final ValueTradingCycleOrderRepository valueTradingCycleOrderRepository;
    private final MarketMakerStrategy marketMakerStrategy;
    private final Clock clock;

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
     * <p>
     * 목록에 없는 검사: 봇 회원이면 종목 봇 강도가 {@code OFF}일 때 {@code BOT_TRADING_DISABLED}로 거절한다.
     * 매수 예약액은 주문가 × 수량(unit)에 올림 수수료를 더한 값이다.
     * <b>호출하는 곳</b> — {@code OrderController.placeOrder}, {@code BotEngine.tick}, {@link #modifyOrder}(취소 뒤 재접수).
     *
     * @param memberId 주문자 회원 ID
     * @param request  종목·방향·가격·수량
     * @return 접수 결과(주문 ID·체결 상태)
     */
    @Transactional
    public OrderResponse placeOrder(long memberId, OrderRequest request) {
        return placeOrder(memberId, request, false, null, true);
    }

    /**
     * 봇 전략이 관리하는 호가를 접수한다. 전략 내부 정합화를 다시 호출하지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketMakerReconciler.submitLevels}(정합화 안에서 MM 주문 제출). 여기서 정합화를 또 부르면 재귀가 된다.
     */
    @Transactional
    public OrderResponse placeBotOrder(long memberId, OrderRequest request) {
        return placeOrder(memberId, request, false, null, false);
    }

    /**
     * Value 회차 관계를 매칭 전에 저장해 즉시 체결도 같은 회차에 반영한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.submit}. 앞뒤 MM 정합화는 그 서비스가 직접 하므로 여기서는 하지 않는다.
     */
    @Transactional
    public OrderResponse placeCycleOrder(long memberId, OrderRequest request, long cycleId) {
        return placeOrder(memberId, request, false, cycleId, false);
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
        return Optional.ofNullable(placeOrder(memberId, request, true, null, true));
    }

    /**
     * 공개 접수 메서드 넷과 {@link #modifyOrder}가 모이는 실제 접수 경로. 선수 락 → (사전 정합화) → 공유 코어 접수·매칭 → (사후 정합화).
     *
     * @param postOnly 참이면 체결 가능한 상대가 있을 때 접수하지 않는다
     * @param cycleId Value 회차 ID. 있으면 주문 저장 직후 매칭 전에 회차 연결을 남긴다
     * @param reconcile 참이면 명령 전·후에 MM 호가를 정합화한다. 정합화 안에서 부를 때는 거짓
     * @return 접수된 주문 응답. post-only로 보류했으면 {@code null}
     */
    private OrderResponse placeOrder(long memberId, OrderRequest request, boolean postOnly,
                                     Long cycleId, boolean reconcile) {
        Player player = playerRepository.findWithLockById(request.playerId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        if (player.getStatus() != PlayerStatus.LISTED) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_LISTED);
        }

        // 명령 전 MM 정합화 — 상장 직후·재시작·직전 자원 변화로 비어 있는 MM 호가를 먼저 맞춘다.
        if (reconcile) {
            marketMakerStrategy.reconcile(player);
        }

        // 검증 → 예약 → 저장 → 매칭은 공유 코어가 한다.
        Order order = orderExecutor.submit(player, memberId, request, postOnly, savedOrder -> {
            if (cycleId != null) {
                valueTradingCycleOrderRepository.save(new ValueTradingCycleOrder(savedOrder.getId(), cycleId));
            }
        });
        if (order == null) {
            return null;
        }

        // 체결로 바뀐 N·자산을 같은 선수 락 안에서 MM 호가에 반영한다.
        if (reconcile) {
            marketMakerStrategy.reconcile(player);
        }

        return toOrderResponse(order);
    }

    /**
     * 수량 기반 MM 종목의 MM 호가를 선수 락 아래에서 정합화한다. 새 MM 상태가 없는 종목이면 아무것도 하지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(새 MM 봇 차례. 시작·복구·설정 전환·배당으로 바뀐 자산 반영).
     *
     * @param playerId 종목 ID
     */
    @Transactional
    public void reconcileMarketMaker(long playerId) {
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        marketMakerStrategy.reconcile(player);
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
        return placeOrder(memberId, replacementRequest, false, null, true);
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
        cancelOrder(memberId, orderId, true);
    }

    /**
     * 봇 전략의 취소 명령. 취소 도중 같은 전략을 재호출하지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketMakerReconciler}(계획에 없는 MM 주문·OFF 정지), {@code ValueTradingCycleService}(회차 주문 정리).
     */
    @Transactional
    public void cancelBotOrder(long memberId, long orderId) {
        cancelOrder(memberId, orderId, false);
    }

    /**
     * 두 공개 취소 메서드가 모이는 실제 취소 경로. 선수 락 → 주문 락·소유자 확인 → 예약 해제 → (사후 정합화).
     *
     * @param reconcile 참이면 취소 뒤 MM 호가를 정합화한다. 정합화·회차 판단 안에서 부를 때는 거짓
     */
    private void cancelOrder(long memberId, long orderId, boolean reconcile) {
        long playerId = orderRepository.findPlayerIdByOrderId(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        Order order = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));
        verifyOrderOwner(order, memberId);
        orderExecutor.cancel(order);
        log.info("Member order cancelled. memberId={}, orderId={}, playerId={}", memberId, orderId, playerId);

        // 취소로 바뀐 호가창을 같은 선수 락 안에서 MM 호가에 반영한다.
        if (reconcile) {
            marketMakerStrategy.reconcile(player);
        }
    }

    /** 다른 회원의 주문이면 존재를 드러내지 않도록 {@code ORDER_NOT_FOUND}로 거절한다. 호출: {@link #cancelOrder}, {@link #modifyOrder}. */
    private void verifyOrderOwner(Order order, long memberId) {
        if (order.getMember().getId() != memberId) {
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
        }
    }

    /**
     * 봇 한 명이 담당 선수에 낸 활성 주문을 모두 취소하고 예약 자산을 해제한다.
     * <p>
     * {@link #cancelOrder(long, long)}는 사용자가 취소할 주문 ID 하나를 알고 호출하는
     * 단건 경로다.<br>반면 {@code BotEngine}은 봇 회원 ID와 담당 선수 ID만 알고 있으며,
     * 새 주문을 평가하기 전에 그 조합의 활성 주문을 전부 교체해야 한다.<br>Engine이 주문을
     * 직접 조회해 {@code cancelOrder}를 반복 호출하면 활성 주문을 고르는 책임이 Engine으로
     * 새고, 주문마다 트랜잭션이 끝나 뒤쪽 취소가 실패했을 때 앞쪽 주문만 취소될 수 있다.
     * <br><br><b>그래서 이 메서드가 대상 조회부터 전체 취소·예약 해제까지 한 트랜잭션으로 묶는다.</b>
     * <p>
     * 단건 취소와 같은 player 락을 먼저 잡되, 지갑·보유 행은 방향별 합계를 계산한 뒤
     * 한 번씩만 잠근다. {@code BotEngine}은 이 메서드가 끝난 뒤 새 스냅샷을 만든다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(봇마다 평가 전), {@code BotOrderTtlSweeper.tick}(TTL이 지난 조합).
     *
     * @param memberId 봇 회원 ID
     * @param playerId 담당 선수 ID
    */
    @Transactional
    public void cancelActiveOrders(long memberId, long playerId) {
        // 체결·신규 주문과 같은 선수 락으로 취소 대상을 고정한다.
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        List<Order> activeOrderList = orderRepository
                .findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                        memberId,
                        playerId,
                        List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED)
                );

        if (activeOrderList.isEmpty()) {
            return;
        }

        // 활성 주문을 취소하고, 방향별로 해제할 예약 자산을 합산한다.
        Instant now = clock.instant();
        long buyReservationUnit = 0L;
        long sellReservationQuantity = 0L;

        for (Order order : activeOrderList) {
            order.cancel(now);

            if (order.getSide() == OrderSide.BUY) {
                buyReservationUnit = Math.addExact(
                        buyReservationUnit,
                        orderExecutor.remainingBuyReservationUnit(order)
                );
            } else {
                sellReservationQuantity = Math.addExact(
                        sellReservationQuantity,
                        order.getRemainingQuantity()
                );
            }
        }

        // 합산한 예약을 지갑과 보유 행에서 한 번씩 해제한다.
        if (buyReservationUnit > 0L) {
            Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                    .orElseThrow(() -> new IllegalStateException(
                            "wallet not found. memberId=" + memberId
                    ));
            wallet.releaseReserved(buyReservationUnit);
        }

        if (sellReservationQuantity > 0L) {
            Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(
                            memberId,
                            playerId
                    )
                    .orElseThrow(() -> new IllegalStateException(
                            "holding not found. memberId=" + memberId + " playerId=" + playerId
                    ));
            holding.releaseReserved(sellReservationQuantity);
        }
        log.debug("Active orders cancelled. memberId={}, playerId={}, orderCount={}",
                memberId, playerId, activeOrderList.size());

        // 취소로 바뀐 호가창을 같은 선수 락 안에서 MM 호가에 반영한다.
        marketMakerStrategy.reconcile(player);
    }

    /**
     * 종목의 모든 봇 활성 주문을 취소하고 회원별 예약 자산을 해제한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ListingService.changeBotIntensity}(관리자가 종목 봇 강도를 바꿀 때).
     * 주문은 회원 ID 순으로 잠겨 오고, 지갑·보유 행도 회원 ID 오름차순({@code TreeMap}·{@code TreeSet})으로 잠가 체결 경로와 교착하지 않는다.
     *
     * @param playerId 봇 주문을 정리할 선수 ID
     */
    @Transactional
    public void cancelActiveBotOrders(long playerId) {
        // 체결·신규 주문과 같은 선수 락으로 취소 대상을 고정한다.
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        // 수량 기반 MM의 지속 호가는 여기서 지우지 않는다. OFF면 아래 정합화가 정상 취소하고, LOW면 그대로 유지한다.
        Long ladderMarketMakerId = marketMakerStrategy.ladderMarketMakerId(playerId).orElse(null);
        List<Order> activeOrderList = orderRepository
                .findWithLockByPlayerIdAndBotRoleAndStatusInOrderByMemberIdAscCreatedAtAscIdAsc(
                        playerId,
                        List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED)
                )
                .stream()
                .filter(order -> !order.getMember().getId().equals(ladderMarketMakerId))
                .toList();

        // 모든 주문에 같은 시각으로 취소를 반영하고, 회원별 예약 해제량을 합산한다.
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

        // 회원 ID 오름차순으로 지갑·보유 행을 잠그고 합산한 예약을 한 번씩 해제한다.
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
        log.info("Active bot orders cancelled. playerId={}, orderCount={}, memberCount={}",
                playerId, activeOrderList.size(), memberIdSet.size());

        // 강도 전환을 MM 호가에 반영한다. OFF면 MM 주문을 정상 취소하고, LOW면 자산이 허용하는 호가를 유지한다.
        marketMakerStrategy.reconcile(player);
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
                order.getCreatedAt()
        );
    }
}
