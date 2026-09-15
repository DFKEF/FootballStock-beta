package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 공포형 투자자 (§7.2) — 악재에는 급히 팔고, 호재에는 일부 현금으로 안도 매수한다.
 * 시간 부족 시 가장 먼저 잘리는 컷 순서 1번 전략.
 * <p>
 * 한 틱에 악재와 호재가 함께 보여도 악재 매도를 먼저 선택한다. 악재가 없을 때만
 * 호재 매수를 검토하므로, 이벤트 다리는 매수·매도 중 하나만 나간다. 다만 같은 방향의
 * 라이브 평점 밸브 주문이 더해질 수 있어 한 번의 평가는 최대 2건까지 반환한다.
 * <p>
 * 비율은 BP 정수로 계산한다. 1BP는 0.01%, 100BP는 1%, 10,000BP는 100%다.
 * 예를 들어 dumpRate 0.05는 500BP이며 기준가의 95%에 매도 주문을 낸다.
 * 가격·예산·수량은 정수 단위이므로 나눗셈의 나머지는 버린다.
 */
@Component
public class PanicStrategy implements BotStrategy {

    /** 안도 매수·매수 밸브 가격의 고정 할증률. 200BP는 기준가 대비 2%다. */
    private static final long RELIEF_BUY_PREMIUM_BP = 200L;

    /** 매도 밸브 가격의 고정 할인율. 200BP는 기준가 대비 2%다. */
    private static final long VALVE_SELL_DISCOUNT_BP = 200L;

    /** 같은 방향 이벤트가 다건일 때 수량 비율에 곱하는 배수의 상한. */
    private static final long MAX_EVENT_DIRECTION_MULTIPLIER = 2L;

    /** 매수 밸브가 열리는 평점 하한(milli). 이 값부터 0.1(=100milli)마다 1계단이다. */
    private static final int RATING_BUY_THRESHOLD_MILLI = 7_000;

    /** 매도 밸브가 열리는 평점 상한(milli). 이 값 밑으로 0.1(=100milli)마다 1계단이다. */
    private static final int RATING_SELL_THRESHOLD_MILLI = 6_500;

    /** 평점 계단 하나의 폭(milli). 0.1 평점마다 1계단이다. */
    private static final int RATING_STEP_MILLI = 100;

    /** 계단 하나가 가용 자산에서 차지하는 비율. 200BP는 2%다. */
    private static final long RATING_STEP_BP = 200L;

    /** 보이면 즉시 투매를 검토하는 악재 타입. */
    private static final Set<EventType> BAD_EVENTS = Set.of(
            EventType.INJURY,
            EventType.RED_CARD,
            EventType.SUSPENSION
    );

    /** 악재가 없을 때 안도 매수를 검토하는 호재 타입. */
    private static final Set<EventType> GOOD_EVENTS = Set.of(
            EventType.GOAL,
            EventType.ASSIST,
            EventType.RETURN
    );

    /** 이벤트 한 건의 판정 결과. */
    private enum EventJudgement {
        BAD, GOOD, NEUTRAL
    }

    /**
     * 봇에게 보이는 이벤트와 라이브 평점으로 이번 틱의 주문 의도를 결정한다.
     * 처리 순서는 이벤트 판정(악재 우선 매도, 호재 매수), 라이브 평점 밸브다.
     * 계산된 수량이 1주보다 작으면 조용히 관망한다.
     * <p>
     * 구현 순서:
     * <ol>
     *   <li>보이는 이벤트를 판정표로 악재·호재·중립으로 나누고 방향별로 센다.
     *   <li>같은 틱에 악재와 호재가 같이 보이면 악재 방향을 우선한다. 버려진 호재는 잊는다.
     *   <li>안도 매수와 매수 밸브가 함께 쓰는 기준가 2% 할증가를 미리 구해 둔다.
     *   <li>이벤트 주문이 쓰고 남은 자산을 밸브가 이어 쓸 수 있도록 미리 잡아 둔다.
     *   <li>dumpRate는 기준가에서 내릴 비율, dumpPortion은 가용 재고 중 팔 비율이다.
     *   <li>매도가는 기준가에서 dumpRate만큼 내리고, 같은 방향 악재가 여러 건이면
     *       dumpPortion을 두 배까지 키운다.
     *   <li>buyPortion은 가용 현금 중 이번 안도 매수에 사용할 비율이다.
     *   <li>같은 방향 호재가 여러 건이면 buyPortion도 두 배까지 키우고, 주문가 × 수량 +
     *       올림수수료가 배정 예산을 넘지 않는 최대 정수 수량을 고른다.
     *   <li>평점이 없으면 밸브·워터마크 모두 정지한다.
     *   <li>매수·매도 계단은 각각 (현재 계단 − 이미 낸 계단)이다.
     *   <li>악재가 매도를 냈으면 매수 밸브를, 호재가 매수를 냈으면 매도 밸브를 생략한다.
     *       같은 방향이면 이벤트가 쓰고 남은 자산으로 밸브가 이어 낸다.
     * </ol>
     *
     * @param ctx 지연 필터를 통과한 이벤트와 취소 후 가용 자산이 담긴 봇 스냅샷
     * @return 이벤트 주문(있으면 먼저), 밸브 주문(있으면 다음) 순서의 목록. 없으면 빈 목록
     */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        List<OrderIntent> orderIntents = new ArrayList<>();

        /*
            1. 보이는 이벤트를 판정표로 악재·호재·중립으로 나누고 방향별로 센다.
            for문으로 쓴 이유: long 변수 때문에
        */

        long badEventCount = 0L;
        long goodEventCount = 0L;
        for (BotVisibleEvent event : ctx.visibleEvents()) {
            EventJudgement judgement = judge(event, ctx);
            if (judgement == EventJudgement.BAD) {
                badEventCount++;
            } else if (judgement == EventJudgement.GOOD) {
                goodEventCount++;
            }
        }

        /*
            2. 같은 틱에 악재와 호재가 같이 보이면 악재 방향을 우선한다. 버려진 호재는 잊는다.
         */
        boolean eventIsSell = badEventCount > 0L;
        boolean eventIsBuy = !eventIsSell && goodEventCount > 0L;

        /*
            3. 안도 매수와 매수 밸브가 함께 쓰는 기준가 2% 할증가를 미리 구해 둔다.
         */
        long reliefBuyPricePt = Math.floorDiv(
                Math.multiplyExact(ctx.referencePricePt(), BotStrategy.BP_DENOMINATOR + RELIEF_BUY_PREMIUM_BP),
                BotStrategy.BP_DENOMINATOR
        );

        /*
            4. 이벤트 주문이 쓰고 남은 자산을 밸브가 이어 쓸 수 있도록 미리 잡아 둔다.
            이벤트가 없거나 반대 방향이면 가용 자산 그대로가 밸브의 기준 금액이 된다.
         */
        long remainingBalanceUnit = ctx.availableBalanceUnit();
        long remainingQuantity = ctx.availableQuantity();

        if (eventIsSell) {

            /*
                5. dumpRate는 기준가에서 내릴 비율, dumpPortion은 가용 재고 중 팔 비율이다.
             */
            int dumpRateBp = BotStrategy.rateBp(ctx.params(), "dumpRate");
            int dumpPortionBp = BotStrategy.rateBp(ctx.params(), "dumpPortion");
            if (dumpRateBp < 0 || dumpRateBp >= BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("dumpRate must be in [0, 1)");
            }
            if (dumpPortionBp <= 0 || dumpPortionBp > BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("dumpPortion must be in (0, 1]");
            }

            /*
                6. 매도가는 기준가에서 dumpRate만큼 내린다. 같은 방향 악재가 n건이면
                dumpPortion에 min(n, 2)를 곱하고, 곱한 비율이 100%를 넘지 않도록 자른다.
             */
            long sellPricePt = Math.floorDiv(
                    Math.multiplyExact(ctx.referencePricePt(), BotStrategy.BP_DENOMINATOR - dumpRateBp),
                    BotStrategy.BP_DENOMINATOR
            );
            long dumpPortionMultipliedBp = Math.min(
                    Math.multiplyExact(dumpPortionBp, Math.min(badEventCount, MAX_EVENT_DIRECTION_MULTIPLIER)),
                    BotStrategy.BP_DENOMINATOR
            );
            long sellQuantity = Math.floorDiv(
                    Math.multiplyExact(ctx.availableQuantity(), dumpPortionMultipliedBp),
                    BotStrategy.BP_DENOMINATOR
            );

            // 비율을 적용한 결과가 1주 미만이면 0주 주문 대신 관망한다.
            if (sellQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.SELL, sellPricePt, sellQuantity));
            }
            remainingQuantity = ctx.availableQuantity() - sellQuantity;

        } else if (eventIsBuy) {

            /*
                7. buyPortion은 가용 현금 중 이번 안도 매수에 사용할 비율이다.
             */

            int buyPortionBp = BotStrategy.rateBp(ctx.params(), "buyPortion");
            if (buyPortionBp <= 0 || buyPortionBp > BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("buyPortion must be in (0, 1]");
            }

            /*
                8. 같은 방향 호재가 n건이면 buyPortion에 min(n, 2)를 곱하고,
                   곱한 비율이 100%를 넘지 않도록 자른다.
                   주문가 × 수량 + 올림수수료 ≤ 배정 예산을 만족하는 최대 정수 수량을 고른다.

                   잔액은 unit, 가격은 pt이므로 Money.ptToUnit으로 단위를 맞춘다.
             */
            long buyPortionMultipliedBp = Math.min(
                    Math.multiplyExact(buyPortionBp, Math.min(goodEventCount, MAX_EVENT_DIRECTION_MULTIPLIER)),
                    BotStrategy.BP_DENOMINATOR
            );
            long buyBudgetUnit = Math.floorDiv(
                    Math.multiplyExact(ctx.availableBalanceUnit(), buyPortionMultipliedBp),
                    BotStrategy.BP_DENOMINATOR
            );
            long buyQuantity = Math.floorDiv(
                    Math.multiplyExact(buyBudgetUnit, BotStrategy.BP_DENOMINATOR),
                    Math.multiplyExact(Money.ptToUnit(reliefBuyPricePt), BotStrategy.BP_DENOMINATOR + ctx.feeRateBp())
            );

            // 배정 예산이 1주 가격보다 작으면 0주 주문 대신 관망한다.
            long spentUnit = 0L;
            if (buyQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.BUY, reliefBuyPricePt, buyQuantity));
                long costUnit = Math.multiplyExact(Money.ptToUnit(reliefBuyPricePt), buyQuantity);
                spentUnit = Math.addExact(costUnit, Money.feeCeilUnit(costUnit, ctx.feeRateBp()));
            }
            remainingBalanceUnit = ctx.availableBalanceUnit() - spentUnit;
        }

        /*
            9. 평점이 없으면 밸브·워터마크 모두 정지한다.
         */
        if (ctx.ratingMilli() == null) {
            return orderIntents;
        }

        /*
            10. 매수·매도 계단은 각각 (현재 계단 − 이미 낸 계단)이다. milli 값을 먼저
            빼면 워터마크 근처에서 반올림 오차가 생기므로, 계단 수를 따로 구한 뒤에 뺀다.
         */
        int ratingMilli = ctx.ratingMilli();
        long buyStepsNow = ratingMilli < RATING_BUY_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(ratingMilli - RATING_BUY_THRESHOLD_MILLI, RATING_STEP_MILLI) + 1L;
        long buyStepsPaid = ctx.buyWatermarkMilli() < RATING_BUY_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(ctx.buyWatermarkMilli() - RATING_BUY_THRESHOLD_MILLI, RATING_STEP_MILLI) + 1L;
        long buySteps = Math.max(0L, buyStepsNow - buyStepsPaid);

        long sellStepsNow = ratingMilli >= RATING_SELL_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(RATING_SELL_THRESHOLD_MILLI - 1L - ratingMilli, RATING_STEP_MILLI) + 1L;
        long sellStepsPaid = ctx.sellWatermarkMilli() >= RATING_SELL_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(RATING_SELL_THRESHOLD_MILLI - 1L - ctx.sellWatermarkMilli(), RATING_STEP_MILLI) + 1L;
        long sellSteps = Math.max(0L, sellStepsNow - sellStepsPaid);

        /*
            11. 악재 이벤트가 매도를 냈으면 매수 밸브는 생략하고,
                호재 이벤트가 매수를 냈으면 매도 밸브는 생략한다(대칭 규칙).
                같은 방향이면 이벤트가 쓰고 남은 자산을 밸브가 이어 쓴다.
         */
        if (buySteps > 0L && !eventIsSell) {
            long buyStepBp = Math.min(Math.multiplyExact(buySteps, RATING_STEP_BP), BotStrategy.BP_DENOMINATOR);
            long buyBudgetUnit = Math.floorDiv(
                    Math.multiplyExact(remainingBalanceUnit, buyStepBp), BotStrategy.BP_DENOMINATOR);
            long buyQuantity = Math.floorDiv(
                    Math.multiplyExact(buyBudgetUnit, BotStrategy.BP_DENOMINATOR),
                    Math.multiplyExact(Money.ptToUnit(reliefBuyPricePt), BotStrategy.BP_DENOMINATOR + ctx.feeRateBp())
            );
            if (buyQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.BUY, reliefBuyPricePt, buyQuantity));
            }
        } else if (sellSteps > 0L && !eventIsBuy) {
            long sellStepBp = Math.min(Math.multiplyExact(sellSteps, RATING_STEP_BP), BotStrategy.BP_DENOMINATOR);
            long valveSellPricePt = Math.floorDiv(
                    Math.multiplyExact(ctx.referencePricePt(), BotStrategy.BP_DENOMINATOR - VALVE_SELL_DISCOUNT_BP),
                    BotStrategy.BP_DENOMINATOR
            );
            long sellQuantity = Math.floorDiv(
                    Math.multiplyExact(remainingQuantity, sellStepBp), BotStrategy.BP_DENOMINATOR);
            if (sellQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.SELL, valveSellPricePt, sellQuantity));
            }
        }

        return orderIntents;
    }

    /**
     * 이벤트 한 건을 담당 선수 기준 악재·호재·중립으로 판정한다 (§2.3 판정표).
     * {@code VAR_CANCEL}은 이름이 아니라 취소된 원본 타입과 취소 행의 소유자로 판정하며,
     * 그 결과로 바로 반환해 아래 득점자 변경 규칙으로 흘러들지 않는다.
     *
     * @param event 판정할 이벤트
     * @param ctx   본인·상대 팀 판정에 쓰는 담당 선수 컨텍스트
     * @return 이 이벤트의 판정 결과
     */
    private EventJudgement judge(BotVisibleEvent event, BotContext ctx) {
        // 본인 여부: 이벤트 행이나 담당 선수 어느 한쪽이라도 null이면 본인이 아니다.
        boolean isSelf = event.externalPlayerId() != null
                && ctx.externalPlayerId() != null
                && event.externalPlayerId().equals(ctx.externalPlayerId());

        // 상대 팀 여부: 팀 정보가 한쪽이라도 null이면 상대 팀이 아니다.
        boolean isOpponentTeam = event.externalTeamId() != null
                && ctx.externalTeamId() != null
                && !event.externalTeamId().equals(ctx.externalTeamId());

        if (event.eventType() == EventType.VAR_CANCEL) {
            boolean cancelsScoring = event.supersededEventType() == EventType.GOAL
                    || event.supersededEventType() == EventType.ASSIST;
            return (cancelsScoring && isSelf) ? EventJudgement.BAD : EventJudgement.NEUTRAL;
        }

        /*
            득점자 변경: 새 GOAL이 담당 선수의 옛 GOAL·ASSIST를 덮으면 옛 득점자에게 악재다.
            취소와 마찬가지로 원본 타입을 안 보면 판정을 그르친다.
         */
        boolean supersedesAssignedScoring =
                (event.supersededEventType() == EventType.GOAL || event.supersededEventType() == EventType.ASSIST)
                        && event.supersededExternalPlayerId() != null
                        && ctx.externalPlayerId() != null
                        && event.supersededExternalPlayerId().equals(ctx.externalPlayerId());
        if (supersedesAssignedScoring) {
            return EventJudgement.BAD;
        }

        // 본인의 부상·퇴장·징계는 악재다.
        if (isSelf && BAD_EVENTS.contains(event.eventType())) {
            return EventJudgement.BAD;
        }
        // 타인이면서 상대 팀의 GOAL은 악재다.
        if (!isSelf && isOpponentTeam && event.eventType() == EventType.GOAL) {
            return EventJudgement.BAD;
        }
        // 본인의 골·도움·복귀는 호재다.
        if (isSelf && GOOD_EVENTS.contains(event.eventType())) {
            return EventJudgement.GOOD;
        }
        return EventJudgement.NEUTRAL;
    }
}
