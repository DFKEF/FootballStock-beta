package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.BotOrderPriceData.PriceSelection;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.repository.OrderRepository.OrderBookLevel;
import java.util.List;
import java.util.Comparator;
import java.util.Objects;

/**
 * DB·Spring 상태 없이 확정 수량과 실제 반대 호가로 신규 지정가를 고른다.
 * <p><b>왜 있나</b>: 전략이 정한 가격은 "이보다 비싸게 사지 않는다(매도는 싸게 팔지 않는다)"는 한도다.
 * 한도 그대로 걸면 이미 더 싼 매도 호가가 충분해도 한도 가격으로 주문이 남는다. 그래서 확정 수량을 채우는 데
 * 필요한 마지막 실제 호가를 찾아 그 가격을 지정가로 쓴다.
 * <p><b>쓰는 곳</b>: {@code BotOrderService.prepareNewSignals}(모멘텀·패닉 새 근거), {@code ValueTradingCycleService.submit}(Value 회차 주문).
 * 두 곳 모두 필드에서 직접 만든다(Spring 빈이 아니다).
 */
public class BotOrderPriceCalculator {
    /**
     * 매수 상한은 접수 상한 이하로, 매도 하한은 접수 하한·1pt 이상으로 제한한다.
     * <p>예: 매수 한도 120pt, 접수 범위 70~110pt면 유효 한도는 110pt다.
     *
     * @return 전략 한도를 접수 범위 안으로 당긴 유효 한도(pt)
     * @throws IllegalArgumentException 양의 접수 범위가 유효하지 않거나 전략 한도와 겹치지 않을 때
     */
    public long effectiveLimitPt(OrderSide side, long strategyLimitPt, long lowerPt, long upperPt) {
        // 전략 한도와 양의 정수 접수 범위가 겹치는지 확인한다.
        Objects.requireNonNull(side, "side");
        if (lowerPt < 1L || lowerPt > upperPt) {
            throw new IllegalArgumentException("invalid admission price range");
        }

        long effectiveLimitPt = side == OrderSide.BUY
                ? Math.min(strategyLimitPt, upperPt)
                : Math.max(Math.max(strategyLimitPt, lowerPt), 1L);
        if (effectiveLimitPt < lowerPt || effectiveLimitPt > upperPt) {
            throw new IllegalArgumentException("strategy limit outside admission price range");
        }

        return effectiveLimitPt;
    }

    /**
     * 유리한 실제 반대 호가부터 확정 수량을 채우며, 부족하면 유효 한도에 지정가를 둔다.
     * 범위 밖에 남아 있는 유리한 대기 호가도 물량에 포함하고 새 지정가만 접수 범위로 보정한다.
     * <p>예: 30주 매수, 매도 호가 100pt 10주·102pt 15주·105pt 20주, 유효 한도 110pt면
     * 105pt에서 누적 45주로 30주를 넘으므로 지정가는 105pt다.
     *
     * @param levels 반대 방향 가격 단계별 잔량. 방향·가격이 맞지 않거나 잔량이 0인 단계는 걸러 낸다
     * @return 고른 지정가와 확인한 물량·마지막 필요 호가
     * @throws IllegalArgumentException 목표 수량이 양수가 아니거나 가격 범위가 유효하지 않을 때
     * @throws ArithmeticException 확인한 잔량의 합이 long 범위를 넘을 때
     */
    public PriceSelection selectPrice(OrderSide side, long strategyLimitPt, long lowerPt,
                                      long upperPt, long quantity, List<OrderBookLevel> levels) {
        // 수량을 고정한 뒤 체결 가능한 실제 반대 호가만 유리한 가격순으로 정렬한다.
        if (quantity <= 0L) {
            throw new IllegalArgumentException("target quantity must be positive");
        }

        long effectiveLimitPt = effectiveLimitPt(side, strategyLimitPt, lowerPt, upperPt);
        String counterSide = side == OrderSide.BUY ? "SELL" : "BUY";
        Comparator<OrderBookLevel> priceOrder = Comparator.comparingLong(OrderBookLevel::getPrice);
        if (side == OrderSide.SELL) {
            priceOrder = priceOrder.reversed();
        }

        List<OrderBookLevel> eligibleLevels = levels.stream()
                .filter(level -> counterSide.equals(level.getSide()) && level.getQuantity() > 0L)
                .filter(level -> side == OrderSide.BUY
                        ? level.getPrice() <= effectiveLimitPt : level.getPrice() >= effectiveLimitPt)
                .sorted(priceOrder)
                .toList();

        // 앞 단계의 누적 잔량에 의존하므로 순차적으로 목표 수량까지 확인한다.
        long observedQuantity = 0L;
        for (OrderBookLevel level : eligibleLevels) {
            observedQuantity = Math.addExact(observedQuantity, level.getQuantity());
            if (observedQuantity >= quantity) {
                long selectedPricePt = side == OrderSide.BUY
                        ? Math.max(level.getPrice(), lowerPt) : Math.min(level.getPrice(), upperPt);
                return new PriceSelection(strategyLimitPt, effectiveLimitPt, quantity,
                        observedQuantity, level.getPrice(), true, selectedPricePt);
            }
        }

        // 한도 안 잔량으로 다 채우지 못하면 유효 한도에 걸어 두고 나머지는 대기시킨다.
        return new PriceSelection(strategyLimitPt, effectiveLimitPt, quantity,
                observedQuantity, null, false, effectiveLimitPt);
    }
}
