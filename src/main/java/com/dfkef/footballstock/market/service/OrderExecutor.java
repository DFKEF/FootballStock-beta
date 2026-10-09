package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.OrderRejectionReason;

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
import com.dfkef.footballstock.market.dto.OrderExecutionData.OrderValidationResult;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.market.service.OrderValidator.PriceBand;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 공유 주문 실행 코어 — 검증 → 예약 → 저장 → {@link MatchingEngine} → {@link TradeSettler}, 그리고 취소·예약 해제.
 * <p>
 * <b>왜 있나</b>: 주문의 알맹이(검증·예약·저장·매칭·예약 해제)를 트랜잭션·선수 락·MM 정합화라는 껍데기와 떼어 둔다.
 * <ul>
 *   <li>{@code OrderService}는 "주문 이벤트를 보낼지, 매칭 전에 어떤 연결을 남길지"만 바꿔 같은 알맹이를 쓴다.</li>
 *   <li>MM·Value 계산은 실제 접수와 같은 밴드·수수료율·남은 예약 계산을 이 클래스에서 빌려 쓴다.</li>
 * </ul>
 * <p>
 * 선수 행 락과 트랜잭션은 호출부가 먼저 잡는다. 이 클래스는 {@code @Transactional}을 붙이지 않고
 * MM 정합화도 부르지 않는다 — 정합화가 이 코어로 MM 주문을 내므로, 코어가 정합화를 부르면 재귀가 된다.
 * 사용자·봇·MM 모두 같은 지정가·가격시간우선·수수료 규칙을 탄다(D9).
 * <p><b>호출하는 곳</b>
 * <ul>
 *   <li>{@code OrderService}: 접수·취소·접수 검사·기준가. 봇 쪽 주문도 모두 {@code OrderService}를 거쳐 여기에 온다.</li>
 *   <li>{@code MarketMakerOrderManager}·{@code ValueTradingCycleService}: 계산용으로
 *       {@link #priceBand}·{@link #currentFeeRateBp}·{@link #remainingBuyReservationUnit}만 직접 부른다.</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OrderExecutor {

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
     * 선수 락을 잡은 호출부에서 지정가 주문 하나를 접수하고 즉시 매칭한다.
     * <p>
     * 봇 회원이면 종목 봇 강도가 {@code OFF}일 때 {@code BOT_TRADING_DISABLED}로 거절한다.
     * 가격 밴드 ±30%(기준가 = 직전 체결가 또는 상장가)와 자기교차를 검사하고, 매수는 주문가 × 수량에
     * 올림 수수료를 더해, 매도는 수량을 예약한다. 잔량은 호가창에 대기한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.placeOrder}(사용자·봇·MM·Value 회차 주문 모두 이 경로로 모인다).
     * <b>흐름</b>
     * <ol>
     *   <li>봇이면 종목 봇 강도 OFF 여부를 확인한다.</li>
     *   <li>가격 밴드와 자기교차를 검사한다.</li>
     *   <li>post-only면 체결 가능한 상대 호가가 있을 때 여기서 멈춘다.</li>
     *   <li>수수료율을 고정하고 매수는 현금, 매도는 주식을 예약한다.</li>
     *   <li>주문을 저장하고 {@code beforeMatch}를 실행한 뒤 즉시 매칭한다.</li>
     * </ol>
     *
     * @param player 락을 잡은 종목
     * @param memberId 주문자 회원 ID
     * @param request 종목·방향·가격·수량
     * @param postOnly 참이면 체결 가능한 상대 호가가 있을 때 예약·저장 전에 전량 보류한다(기존 MM 경로)
     * @param beforeMatch 주문 저장 직후 매칭 전에 기록해야 할 관계. 일반 주문은 빈 동작
     * @return 저장·매칭된 주문. post-only로 보류했으면 {@code null}
     */
    public Order submit(Player player, long memberId, OrderRequest request, boolean postOnly,
                        Consumer<Order> beforeMatch) {
        return submit(player, memberId, request, postOnly, beforeMatch, null);
    }

    /**
     * 저장된 의도 접수는 검증 때 고정한 수수료율을 그대로 사용한다. 기존 일반 접수는 null로 현재 설정을 읽는다.
     * <p>
     * {@link #checkOrderSubmission}이 예산을 검사한 수수료율과 실제 예약 수수료율이 달라지면 예산을 넘을 수 있어서 같은 값을 넘겨받는다.
     * <b>호출하는 곳</b> — 인자 5개짜리 {@code submit}(null 전달), {@code OrderService.placeOrder}({@code BotOrderService}가 넘긴 {@code OrderValidationResult.feeRateBp} 전달).
     */
    public Order submit(Player player, long memberId, OrderRequest request, boolean postOnly,
                        Consumer<Order> beforeMatch, Integer admittedFeeRateBp) {
        // 주문 FK와 역할 확인에 쓰는 회원 참조(역할을 읽을 때 실제로 조회된다).
        Member member = memberRepository.getReferenceById(memberId);
        if (member.getRole() == Role.BOT && player.getBotIntensity() == BotIntensity.OFF) {
            throw new BusinessException(ErrorCode.BOT_TRADING_DISABLED);
        }

        // 가격 밴드 기준가 — 직전 체결가, 체결이 없으면 상장가(D16).
        orderValidator.validatePriceBand(request.price(), referencePrice(player));

        OrderSide counterSide = request.side() == OrderSide.BUY
                ? OrderSide.SELL
                : OrderSide.BUY;
        // 내 활성 반대 주문의 최우선가. 새 주문 가격이 이 가격과 겹치면 자기 체결이 되므로 거절한다.
        Long bestOwnOppositePrice = orderRepository.findBestOwnOppositePrice(
                memberId,
                request.playerId(),
                counterSide.name()
        ).orElse(null);
        orderValidator.validateSelfCross(request.side(), request.price(), bestOwnOppositePrice);

        // MM 주문은 체결 가능한 상대 호가가 한 건이라도 있으면 예약·저장 전에 전량 보류한다.
        if (postOnly && orderRepository.findBestCounterOrderForUpdate(
                request.playerId(), counterSide.name(), request.price()).isPresent()) {
            return null;
        }

        // 접수 시점 수수료율을 주문에 고정한다(D22). 설정이 바뀌어도 이 주문의 예약·정산은 이 값을 쓴다.
        int feeRateSnapshotBp = admittedFeeRateBp == null
                ? Math.toIntExact(marketConfigService.getLong("fee_rate_bp")) : admittedFeeRateBp;

        if (request.side() == OrderSide.BUY) {
            Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                    .orElseThrow(() -> new IllegalStateException(
                            "wallet not found. memberId=" + memberId
                    ));

            // 탈퇴와 같은 지갑 락 뒤 현재 계정 상태를 확인하고 예약한다.
            requireActiveMember(member);

            long orderAmountUnit = Money.ptToUnit(
                    Math.multiplyExact(request.price(), request.quantity())
            );
            // 매수 예약액 = 주문 금액 + 올림 수수료. 더 싸게 체결되면 차액은 TradeSettler가 돌려준다.
            long feeUnit = Money.feeCeilUnit(orderAmountUnit, feeRateSnapshotBp);
            wallet.reserve(Math.addExact(orderAmountUnit, feeUnit));
        } else {
            // 일반 회원의 매도도 탈퇴와 지갑 락을 공유해 새 주식 예약이 끼어들지 않게 한다.
            if (member.getRole() == Role.USER) {
                walletRepository.findWithLockByMemberId(memberId)
                        .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
                requireActiveMember(member);
            }
            Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(
                            memberId,
                            request.playerId()
                    )
                    .orElseThrow(() -> new BusinessException(ErrorCode.INSUFFICIENT_HOLDING));
            holding.reserve(request.quantity());
        }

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

        // 매칭 안에서 바로 정산이 일어나므로, 정산이 읽어야 할 관계(회차 연결)는 매칭 전에 남긴다.
        beforeMatch.accept(order);
        matchingEngine.match(order);

        if (member.getRole() == Role.BOT) {
            log.debug("Bot order processed. orderId={}, playerId={}, status={}",
                    order.getId(), request.playerId(), order.getStatus());
        } else {
            log.info("Member order processed. memberId={}, orderId={}, playerId={}, side={}, status={}",
                    memberId, order.getId(), request.playerId(), request.side(), order.getStatus());
        }
        return order;
    }

    /**
     * 일반 회원의 새 주문은 탈퇴가 확정된 뒤 접수하지 않는다. 봇의 기존 경로는 유지한다.
     * <p><b>왜 지갑 락 뒤에 보나</b>: 탈퇴({@code AuthService.withdraw})도 같은 지갑 락을 잡는다.
     * 락을 잡은 뒤 DB의 탈퇴 상태를 다시 읽어야, 탈퇴가 끝난 계정에 새 예약이 생기지 않는다.
     * 호출: {@link #submit}(매수 예약 직전, 일반 회원 매도의 보유 예약 직전).
     */
    private void requireActiveMember(Member member) {
        if (member.getRole() == Role.USER && memberRepository.isWithdrawnWithLock(member.getId())) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
    }

    /**
     * 선수 락 아래 예약·주문 저장 전에 정상 접수 거절을 판정한다.
     * 지갑·보유 락을 유지하므로 실제 submit까지 같은 가용 자산을 검증한다.
     * 매칭·저장 오류는 여기서 삼키지 않고 호출 트랜잭션을 롤백한다.
     * <p>
     * <b>왜 있나</b> — {@link #submit}은 거절을 예외로 던진다. 고정 의도는 "확정 거절이면 종료, 기술 실패면 재시도"로
     * 나눠야 하므로, 같은 검사를 예약 전에 돌려 거절 사유를 값으로 받는다.
     * <b>호출하는 곳</b> — {@code OrderService.checkOrderSubmission}(공통 검증).
     * <b>검사 순서</b> — 봇 강도 OFF → 가격 밴드 → 자기교차 → 매수: 고정 예산·가용 현금 / 매도: 가용 보유량.
     *
     * @param fixedBudgetUnit 의도에 고정한 매수 최대 예산(unit). 주문가 × 수량 + 올림 수수료가 이보다 크면 {@code FIXED_BUDGET_EXCEEDED}
     * @return 이번 접수에 쓸 수수료율과 거절 사유(통과면 {@code null})
     */
    public OrderValidationResult checkOrderSubmission(Player player, long memberId, OrderRequest request, long fixedBudgetUnit) {
        /*
            1단계: 이번 접수에 쓸 수수료율을 정하고, 봇 거래가 꺼진 종목이면 거절한다
         */
        int feeRateBp = Math.toIntExact(marketConfigService.getLong("fee_rate_bp"));

        if (memberRepository.getReferenceById(memberId).getRole() == Role.BOT
                && player.getBotIntensity() == BotIntensity.OFF) {
            return new OrderValidationResult(feeRateBp, OrderRejectionReason.BOT_TRADING_DISABLED);
        }

        /*
            2단계: 가격 밴드와 자기교차를 검사한다.
                  기존 검증기는 예외를 던지므로 받아서 거절 사유 값으로 바꾼다
         */
        try {
            orderValidator.validatePriceBand(request.price(), referencePrice(player));

            OrderSide opposite = request.side() == OrderSide.BUY ? OrderSide.SELL : OrderSide.BUY;
            Long ownOppositePrice = orderRepository.findBestOwnOppositePrice(
                    memberId, request.playerId(), opposite.name()).orElse(null);
            orderValidator.validateSelfCross(request.side(), request.price(), ownOppositePrice);
        } catch (BusinessException exception) {
            return new OrderValidationResult(feeRateBp, OrderRejectionReason.fromErrorCode(exception.getErrorCode()));
        }

        /*
            3단계: 자산을 잠가 확인한다.
                  매수는 주문가 × 수량 + 올림 수수료가 고정 예산과 가용 현금 안인지, 매도는 가용 보유량이 충분한지 본다
         */
        if (request.side() == OrderSide.BUY) {
            Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                    .orElseThrow(() -> new IllegalStateException("wallet not found. memberId=" + memberId));

            long amountUnit = Money.ptToUnit(Math.multiplyExact(request.price(), request.quantity()));
            long requiredUnit = Math.addExact(amountUnit, Money.feeCeilUnit(amountUnit, feeRateBp));

            if (requiredUnit > fixedBudgetUnit) {
                return new OrderValidationResult(feeRateBp, OrderRejectionReason.FIXED_BUDGET_EXCEEDED);
            }
            if (requiredUnit > wallet.getBalance()) {
                return new OrderValidationResult(feeRateBp, OrderRejectionReason.INSUFFICIENT_BALANCE);
            }
        } else {
            Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(memberId, request.playerId())
                    .orElse(null);

            if (holding == null || request.quantity() > holding.getQuantity()) {
                return new OrderValidationResult(feeRateBp, OrderRejectionReason.INSUFFICIENT_HOLDING);
            }
        }

        /*
            4단계: 모두 통과하면 거절 사유 없이 수수료율만 돌려준다
         */
        return new OrderValidationResult(feeRateBp, null);
    }

    /**
     * 주문을 취소 상태로 바꾸고 잔량만큼 걸려 있던 예약을 푼다.
     * <p>
     * 매수는 최초 예약액에서 체결마다 소모한 예약액을 뺀 실제 잔액을, 매도는 잔량 수량을 해제한다.
     * 호출부가 선수·주문 행을 이미 잠근 상태여야 한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.cancelOrder}(사용자·봇 취소), {@code OrderService.modifyOrder}(정정 전 기존 주문 취소).
     *
     * @param order 취소할 활성 주문
     */
    public void cancel(Order order) {
        long memberId = order.getMember().getId();
        long playerId = order.getPlayer().getId();
        order.cancel(clock.instant());

        if (order.getSide() == OrderSide.BUY) {
            Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                    .orElseThrow(() -> new IllegalStateException(
                            "wallet not found. memberId=" + memberId
                    ));

            wallet.releaseReserved(remainingBuyReservationUnit(order));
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
     * 주문 접수 때 예약한 금액에서 체결마다 실제로 소모한 주문가 기준 대금·올림 수수료를 뺀다.
     * <p>
     * 잔량 × 주문가로 다시 계산하지 않는 이유 — {@code TradeSettler}가 체결마다 수수료를 올림해 예약에서 소모하므로,
     * 나눠 체결된 주문은 소모 합계가 한 번에 계산한 값과 어긋날 수 있다. 실제 체결 목록을 따라가야 남은 예약과 정확히 맞는다.
     * <b>호출하는 곳</b> — {@link #cancel}, {@code OrderService}(일괄 취소), {@code MarketMakerOrderManager.snapshot}(유지할 매수의 예약금).
     */
    public long remainingBuyReservationUnit(Order order) {
        long orderAmountUnit = Money.ptToUnit(
                Math.multiplyExact(order.getPrice(), order.getQuantity())
        );
        long orderFeeUnit = Money.feeCeilUnit(orderAmountUnit, order.getFeeRateSnapshotBp());
        // 접수 때 잡은 전체 예약액. 아래에서 체결 한 건마다 그 체결이 소모한 몫을 뺀다.
        long remainingReservationUnit = Math.addExact(orderAmountUnit, orderFeeUnit);

        for (Trade trade : tradeRepository.findAllByBuyOrderId(order.getId())) {
            // 체결가가 아니라 주문가 기준이다 — 싸게 체결된 차액은 정산 때 이미 돌려줬다.
            long filledAmountUnit = Money.ptToUnit(
                    Math.multiplyExact(order.getPrice(), trade.getQuantity())
            );
            long filledFeeUnit = Money.feeCeilUnit(
                    filledAmountUnit,
                    order.getFeeRateSnapshotBp()
            );
            remainingReservationUnit = Math.subtractExact(
                    remainingReservationUnit,
                    Math.addExact(filledAmountUnit, filledFeeUnit)
            );
        }
        return remainingReservationUnit;
    }

    /**
     * 지금 새 주문에 적용되는 접수 밴드. 주문 검증과 같은 기준가·같은 계산을 쓴다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketMakerOrderManager.snapshot}, {@code ValueTradingCycleService.evaluate}
     * (접수될 수 없는 가격의 주문을 미리 걸러 낸다).
     *
     * @param player 종목
     * @return 접수 하한·상한(pt)
     */
    public PriceBand priceBand(Player player) {
        return orderValidator.priceBand(referencePrice(player));
    }

    /** 현재 수수료율(bp). 새 주문의 예약·정산에 스냅샷으로 쓰이는 값이다. 호출: {@code MarketMakerOrderManager}, {@code ValueTradingCycleService}(수수료 포함 예산 계산). */
    public int currentFeeRateBp() {
        return Math.toIntExact(marketConfigService.getLong("fee_rate_bp"));
    }

    /** 가격 밴드 기준가 — 직전 체결가, 체결이 없으면 상장가(D16). 호출: {@link #submit}, {@link #priceBand}, {@link #checkOrderSubmission}, {@code OrderService.referencePrice}(같은 패키지라 package-private). */
    long referencePrice(Player player) {
        return tradeRepository.findTopByPlayerIdOrderByIdDesc(player.getId())
                .map(Trade::getPrice)
                .orElse(player.getListingPrice());
    }
}
