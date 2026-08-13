package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.common.Money;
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
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 주문 접수·체결·취소 — 4단계 거래 경로의 조립 서비스 (§11 AI 협업 경계).
 * <p>
 * 접수와 매칭은 하나의 트랜잭션이다 (D21) — 분리하면 가격-시간 우선이 깨진다.
 * 봇({@code BotEngine})도 정확히 이 서비스를 호출한다 — 봇 전용 경로는 만들지 않는다 (D9).
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private final PlayerRepository playerRepository;
    private final OrderRepository orderRepository;
    private final TradeRepository tradeRepository;
    private final MemberRepository memberRepository;
    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;

    private final MarketConfigService marketConfigService;

    private final MatchingEngine matchingEngine;
    private final OrderValidator orderValidator;
    private final Clock clock;

    /**
     * 지정가 주문을 접수하고 즉시 매칭을 시도한다.
     * <p>
     * §6.2 접수+체결 단일 트랜잭션 절차 — 아래 순서가 곧 명세다:
     * <ol>
     *   <li>{@code @Transactional}
     *   <li>player 행 {@code FOR UPDATE} — 종목 직렬화 (D21/D39)
     *   <li>검증: 가격 밴드 ±30%(기준가 = 직전 체결가 또는 상장가), 자기교차, 수량
     *   <li>본인 wallet(BUY: 가격×수량×(1+수수료율) 예약) / holding(SELL: 수량 예약) 잠금
     *       — 부족하면 예외를 던져 롤백
     *   <li>주문 INSERT ({@code status=NEW}, {@code feeRateSnapshotBp} 스냅샷,
     *       {@code createdAt}은 주입된 {@link Clock} 경유)
     *   <li>{@link MatchingEngine#match}로 체결 루프 실행
     *   <li>잔량이 남으면 그대로 호가장에 대기
     * </ol>
     * 커밋 후 WebSocket 발행은 {@code afterCommit}(트랜잭션 밖, Week 4)에서 처리한다.
     *
     * @param memberId 주문자 회원 ID
     * @param request  종목·방향·가격·수량
     * @return 접수 결과(주문 ID·체결 상태)
     */
    @Transactional
    public OrderResponse placeOrder(long memberId, OrderRequest request) {
        Player player = playerRepository.findWithLockById(request.playerId())
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        long referencePrice = tradeRepository.findTopByPlayerIdOrderByIdDesc(request.playerId())
                .map(Trade::getPrice)
                .orElse(player.getListingPrice());
        orderValidator.validatePriceBand(request.price(), referencePrice);

        OrderSide counterSide = request.side() == OrderSide.BUY
                ? OrderSide.SELL
                : OrderSide.BUY;
        Long bestOwnOppositePrice = orderRepository.findBestOwnOppositePrice(
                memberId,
                request.playerId(),
                counterSide.name()
        ).orElse(null);
        orderValidator.validateSelfCross(request.side(), request.price(), bestOwnOppositePrice);

        int feeRateSnapshotBp = Math.toIntExact(marketConfigService.getLong("fee_rate_bp"));

        if (request.side() == OrderSide.BUY) {
            Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                    .orElseThrow(() -> new IllegalStateException(
                            "wallet not found. memberId=" + memberId
                    ));

            long orderAmountUnit = Money.ptToUnit(
                    Math.multiplyExact(request.price(), request.quantity())
            );
            long feeUnit = Money.feeCeilUnit(orderAmountUnit, feeRateSnapshotBp);
            wallet.reserve(Math.addExact(orderAmountUnit, feeUnit));
        } else {
            Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(
                            memberId,
                            request.playerId()
                    )
                    .orElseThrow(() -> new BusinessException(ErrorCode.INSUFFICIENT_HOLDING));
            holding.reserve(request.quantity());
        }

        Member member = memberRepository.getReferenceById(memberId);
        Instant now = clock.instant();
        Order order = orderRepository.save(Order.builder()
                .member(member)
                .player(player)
                .orderSide(request.side())
                .price(request.price())
                .quantity(request.quantity())
                .remainingQuantity(request.quantity())
                .status(OrderStatus.NEW)
                .feeRateSnapshotBp(feeRateSnapshotBp)
                .createdAt(now)
                .updatedAt(now)
                .build());

        matchingEngine.match(order);

        return new OrderResponse(
                order.getId(), order.getStatus().toString(),
                order.getQuantity() - order.getRemainingQuantity(), order.getRemainingQuantity()
        );
    }

    /**
     * 주문을 취소한다.
     * <p>
     * 체결과 같은 player 락을 잡는다 (D21 — 매칭 중인 주문의 취소 경합을 차단).
     * 순서: player 락 → 주문 조회(본인 것·활성 상태 검증) → 잔량을 CANCELLED로 → 예약 해제.
     *
     * @param memberId 취소를 요청한 회원 ID (본인 주문인지 검증에 사용)
     * @param orderId  취소할 주문 ID
     */
    @Transactional
    public void cancelOrder(long memberId, long orderId) {
        long playerId = orderRepository.findPlayerIdByOrderId(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        Order order = orderRepository.findWithLockById(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_NOT_FOUND));

        if (order.getMember().getId() != memberId) {
            throw new BusinessException(ErrorCode.ORDER_NOT_FOUND);
        }

        Instant now = clock.instant();
        order.cancel(now);

        if (order.getSide() == OrderSide.BUY) {
            Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                    .orElseThrow(() -> new IllegalStateException(
                            "wallet not found. memberId=" + memberId
                    ));

            long remainingAmountUnit = Money.ptToUnit(
                    Math.multiplyExact(order.getPrice(), order.getRemainingQuantity())
            );
            long remainingFeeUnit = Money.feeCeilUnit(
                    remainingAmountUnit,
                    order.getFeeRateSnapshotBp()
            );
            wallet.releaseReserved(Math.addExact(remainingAmountUnit, remainingFeeUnit));
        } else {
            Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(
                            memberId,
                            playerId
                    )
                    .orElseThrow(() -> new IllegalStateException(
                            "holding not found. memberId=" + memberId + " playerId=" + playerId
                    ));
            holding.releaseReserved(order.getRemainingQuantity());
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
     *
     * @param memberId 봇 회원 ID
     * @param playerId 담당 선수 ID
    */
    @Transactional
    public void cancelActiveOrders(long memberId, long playerId) {
        // 체결·신규 주문과 같은 선수 락으로 취소 대상을 고정한다.
        playerRepository.findWithLockById(playerId)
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
                long remainingAmountUnit = Money.ptToUnit(
                        Math.multiplyExact(order.getPrice(), order.getRemainingQuantity())
                );
                long remainingFeeUnit = Money.feeCeilUnit(
                        remainingAmountUnit,
                        order.getFeeRateSnapshotBp()
                );
                buyReservationUnit = Math.addExact(
                        buyReservationUnit,
                        Math.addExact(remainingAmountUnit, remainingFeeUnit)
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
    }

    /**
     * 내 주문 목록을 조회한다. 조회 전용이라 락이 불필요하다.
     *
     * @param memberId 조회할 회원 ID
     * @return 해당 회원의 주문 목록
     */
    public List<OrderResponse> getMyOrders(long memberId) {
        List<Order> orderList = orderRepository.findByMemberIdOrderByCreatedAtDesc(memberId);

        return orderList.parallelStream().map(order -> new OrderResponse(
                order.getId(), order.getStatus().toString(),
                order.getQuantity() - order.getRemainingQuantity(), order.getRemainingQuantity()
        )).toList();
    }
}
