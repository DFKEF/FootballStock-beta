package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import com.dfkef.footballstock.bot.engine.BotVisibleEvent;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 공포형 투자자 (§7.2) — 부상·퇴장·벤치행에 과잉 반응해 투매하고, 회복은 느리다.
 * 시간 부족 시 가장 먼저 잘리는 컷 순서 1번 전략.
 * <p>
 * 현재는 수치가 확정된 악재 매도와 GOAL·ASSIST·RETURN 안도 매수를 구현한다.
 * 기대치 회복은 E[s] 상태의 저장 위치가 확정되면 추가한다.
 */
@Component
public class PanicStrategy implements BotStrategy {

    private static final long RELIEF_BUY_PREMIUM_BP = 200L;
    private static final Set<EventType> BAD_EVENTS = Set.of(
            EventType.INJURY,
            EventType.RED_CARD,
            EventType.SUSPENSION
    );
    private static final Set<EventType> GOOD_EVENTS = Set.of(
            EventType.GOAL,
            EventType.ASSIST,
            EventType.RETURN
    );

    /** 확정된 악재가 보이면 현재가보다 낮게 가용 보유량 일부를 매도한다. */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        // 봇에게 현재 보이는 이벤트 중 확정된 악재가 있는지 판정한다.
        boolean hasBadEvent = ctx.visibleEvents().stream()
                .map(BotVisibleEvent::eventType)
                .anyMatch(BAD_EVENTS::contains);

        if (hasBadEvent) {
            if (ctx.availableQuantity() == 0L) {
                return List.of();
            }

            // 봇별 투매 가격과 수량을 부동소수점 없이 계산한다.
            int dumpRateBp = BotStrategy.rateBp(ctx.params(), "dumpRate");
            int dumpPortionBp = BotStrategy.rateBp(ctx.params(), "dumpPortion");
            if (dumpRateBp < 0 || dumpRateBp >= BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("dumpRate must be in [0, 1)");
            }
            if (dumpPortionBp <= 0 || dumpPortionBp > BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("dumpPortion must be in (0, 1]");
            }

            long sellPricePt = Math.floorDiv(
                    Math.multiplyExact(
                            ctx.referencePricePt(),
                            BotStrategy.BP_DENOMINATOR - dumpRateBp
                    ),
                    BotStrategy.BP_DENOMINATOR
            );
            long sellQuantity = Math.floorDiv(
                    Math.multiplyExact(ctx.availableQuantity(), dumpPortionBp),
                    BotStrategy.BP_DENOMINATOR
            );

            if (sellQuantity == 0L) {
                return List.of();
            }

            return List.of(new OrderIntent(
                    ctx.playerId(), OrderSide.SELL, sellPricePt, sellQuantity
            ));
        }

        // 담당 선수의 골·도움·복귀가 보이면 소량 안도 매수한다.
        boolean hasGoodEvent = ctx.visibleEvents().stream()
                .map(BotVisibleEvent::eventType)
                .anyMatch(GOOD_EVENTS::contains);

        if (!hasGoodEvent || ctx.availableBalanceUnit() == 0L) {
            return List.of();
        }

        int buyPortionBp = BotStrategy.rateBp(ctx.params(), "buyPortion");
        if (buyPortionBp <= 0 || buyPortionBp > BotStrategy.BP_DENOMINATOR) {
            throw new IllegalArgumentException("buyPortion must be in (0, 1]");
        }

        long buyPricePt = Math.floorDiv(
                Math.multiplyExact(
                        ctx.referencePricePt(),
                        BotStrategy.BP_DENOMINATOR + RELIEF_BUY_PREMIUM_BP
                ),
                BotStrategy.BP_DENOMINATOR
        );
        long buyBudgetUnit = Math.floorDiv(
                Math.multiplyExact(ctx.availableBalanceUnit(), buyPortionBp),
                BotStrategy.BP_DENOMINATOR
        );
        long buyQuantity = Math.floorDiv(buyBudgetUnit, Money.ptToUnit(buyPricePt));

        if (buyQuantity == 0L) {
            return List.of();
        }

        return List.of(new OrderIntent(
                ctx.playerId(), OrderSide.BUY, buyPricePt, buyQuantity
        ));
    }
}
