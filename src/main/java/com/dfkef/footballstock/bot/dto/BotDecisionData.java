package com.dfkef.footballstock.bot.dto;

import com.dfkef.footballstock.bot.domain.BotObservationType;

import com.dfkef.footballstock.bot.domain.BotDecisionReason;

import com.dfkef.footballstock.bot.domain.BotOrderSignalStatus;

import java.util.List;
import java.time.Instant;
import com.dfkef.footballstock.market.domain.OrderStatus;

/**
 * 전략이 계산한 판단 결과를 {@code BotOrderService}에 전달하는 record 묶음.
 * <p>
 * <b>왜 있나</b> — 전략은 DB·트랜잭션을 모르는 순수 계산으로 두고(D30), 판단 결과(새 주문·취소·상태·근거·관측)를
 * 값으로만 돌려준다. 저장과 접수는 {@code BotOrderService}가 선수 락 아래에서 한다.
 * <p>
 * <b>흐름</b> — {@code BotContextFactory}가 DB의 근거를 {@link SignalSnapshot}으로 복구 → 전략이 {@link Decision}을 반환
 * → {@code BotOrderService.applyBotDecision}이 저장 → PENDING {@link Signal}을 {@code submitBotSignal}이 접수.
 */
public final class BotDecisionData {
    private BotDecisionData() {
    }

    /**
     * 신규 주문과 기존 주문 취소를 구분한 전략 판단.
     * <p>
     * {@code BotStrategy.evaluate}가 만들고 엔진이 주문 서비스에 전달한다.
     * 신규 주문이 비어 있어도 취소 목록에 없는 기존 주문은 유지한다.
     *
     * @param newOrders 신규 지정가 주문 의도. 가격은 pt, 수량은 주 단위
     * @param cancelOrderIds 근거가 무효화된 기존 주문 ID. 체결분이 아닌 잔량만 취소한다
     * @param momentumState 저장할 모멘텀 판단. 해당 없으면 null
     * @param panicState 저장할 경기별 패닉 판단. 해당 없으면 null
     * @param signals 새 고정 의도 또는 기존 근거의 종료 변경
     * @param observations 판단 트랜잭션에서 함께 확정할 입력 관측
     */
    public record Decision(
            List<OrderIntent> newOrders,
            List<Long> cancelOrderIds,
            MomentumData.State momentumState,
            PanicData.State panicState,
            List<Signal> signals,
            List<Observation> observations
    ) {
        public Decision {
            newOrders = List.copyOf(newOrders);
            cancelOrderIds = List.copyOf(cancelOrderIds);
            signals = List.copyOf(signals);
            observations = List.copyOf(observations);
        }

        /**
         * 기존 MM·Value의 순수 주문 계산 결과를 취소 없는 판단으로 전달한다.
         * 패닉도 저장 경로가 아닌 계산 전용 호출({@code PanicStrategy.calculateOrders})에서 쓴다.
         */
        public static Decision orders(List<OrderIntent> newOrders) {
            return new Decision(newOrders, List.of(), null, null, List.of(), List.of());
        }

        /** 최초 수량·가격을 확정한 근거와 신규 주문을 함께 반영한다. 상태·관측·취소는 유지한다. 호출: {@code BotOrderService.prepareNewSignals}. */
        public Decision withFixedSignals(List<Signal> signals) {
            List<OrderIntent> fixedOrders = signals.stream()
                    .filter(signal -> signal.status() == BotOrderSignalStatus.PENDING)
                    .map(Signal::intent)
                    .filter(java.util.Objects::nonNull)
                    .toList();
            return new Decision(fixedOrders, cancelOrderIds, momentumState, panicState, signals, observations);
        }
    }

    /**
     * 고정한 주문 의도와 원본 근거. OrderService가 PENDING 저장 후 별도 접수 트랜잭션에서 사용한다.
     * <p>
     * 전략이 돌려줄 때는 새 근거({@code PENDING}·{@code SKIPPED})나 기존 근거의 종료({@code INVALIDATED})를 뜻한다.
     * 저장된 뒤에는 {@code bot_order_signal.evidence}에 이 record 전체가 JSON으로 들어간다.
     *
     * @param key 봇 안에서 유일한 근거 식별자
     * @param intent 고정 가격(pt)·수량(주)
     * @param budgetUnit 매수의 고정 최대 예산(unit). 매도는 0
     *
     * @param momentumBasis 모멘텀 원래 근거
     * @param panicBasis 패닉 원래 근거
     *
     * @param status PENDING 또는 SKIPPED. 기존 근거를 끝낼 때는 INVALIDATED
     * @param reason 생략·종료 사유
     * @param priceSelection 최초 가격 선택의 한도·물량·결과. 이전 JSON과 전략 판단 단계에서는 null
     */
    public record Signal(
            String key,
            OrderIntent intent,
            long budgetUnit,
            MomentumData.Basis momentumBasis,
            PanicData.Basis panicBasis,
            BotOrderSignalStatus status,
            BotDecisionReason reason,
            BotOrderPriceData.PriceSelection priceSelection
    ) {
        /** 전략은 가격 선택 전 근거를 만든다. 이전 JSON도 선택 결과 없이 복구할 수 있다. */
        public Signal(String key, OrderIntent intent, long budgetUnit, MomentumData.Basis momentumBasis,
                      PanicData.Basis panicBasis, BotOrderSignalStatus status, BotDecisionReason reason) {
            this(key, intent, budgetUnit, momentumBasis, panicBasis, status, reason, null);
        }

        /** 원래 가격·예산·양쪽 근거를 보존하고 무효화 결과를 만든다. */
        public Signal invalidate(BotDecisionReason reason) {
            return new Signal(key, intent, budgetUnit, momentumBasis, panicBasis,
                    BotOrderSignalStatus.INVALIDATED, reason, priceSelection);
        }

        /** LOW 배율 적용 결과를 담는다. 원래 식별자·근거는 바꾸지 않는다. */
        public Signal withFixedIntent(OrderIntent intent, long budgetUnit,
                                      BotOrderSignalStatus status, BotDecisionReason reason) {
            return new Signal(key, intent, budgetUnit, momentumBasis, panicBasis, status, reason, priceSelection);
        }

        /** 수량·예산·원본 근거를 보존하고 최초 선택 지정가와 진단 값을 함께 고정한다. 호출: {@code BotOrderService.prepareNewSignals}(3단계). */
        public Signal withPriceSelection(BotOrderPriceData.PriceSelection priceSelection) {
            return new Signal(key, intent.withPrice(priceSelection.selectedPricePt()), budgetUnit,
                    momentumBasis, panicBasis, status, reason, priceSelection);
        }
    }

    /**
     * Factory가 저장 근거와 orders의 상태를 묶어 전략에 공급한다. 체결 수량은 추정하지 않는다.
     *
     * @param id 저장 근거 ID
     * @param signal 고정 의도와 원본 근거
     * @param orderId 연결 주문 ID. 미접수면 null
     * @param orderStatus 실제 주문 상태. 미접수면 null
     * @param remainingQuantity 실제 미체결 잔량(주). 미접수면 0
     */
    public record SignalSnapshot(
            long id,
            Signal signal,
            Long orderId,
            OrderStatus orderStatus,
            long remainingQuantity
    ) {
        /**
         * 종료되지 않은 의도 또는 실제 잔량 주문인지 확인한다.
         * 아직 접수 전인 PENDING이거나, PLACED이면서 연결 주문이 호가창에 잔량을 남긴 경우만 참이다.
         * 전량 체결된 PLACED는 활성이 아니므로 같은 방향 새 구조·새 근거를 막지 않는다.
         */
        public boolean active() {
            return signal.status() == BotOrderSignalStatus.PENDING
                    || (signal.status() == BotOrderSignalStatus.PLACED
                            && remainingQuantity > 0L
                            && (orderStatus == OrderStatus.NEW || orderStatus == OrderStatus.PARTIALLY_FILLED));
        }
    }

    /**
     * Factory가 노출한 입력을 전략이 반환하고 OrderService가 커밋한다.
     * <p>
     * 커밋되면 {@code BotInputObservation} 행이 되어, 같은 봇에게 같은 입력이 다시 노출되지 않는다.
     *
     * @param kind EVENT 또는 RATING
     * @param key 원본 입력 자연키
     *
     * @param fixtureId 내부 경기 ID
     * @param receivedAt 원본 입력 수신 시각
     */
    public record Observation(BotObservationType kind, String key, Long fixtureId, Instant receivedAt) {
    }
}
