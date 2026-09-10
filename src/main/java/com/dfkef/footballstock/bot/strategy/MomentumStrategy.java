package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 모멘텀 투자자 (§7.2) — 최근 체결가 추세를 추종하고 펀더멘털은 무시한다.
 * 오버슈트를 만들어내는 재미 담당 전략. 시간 부족 시 컷 순서 2번(공포형 다음).
 * 경기 이벤트·평점·공정가는 읽지 않고 현재가와 lookback틱 전 가격만 비교한다.
 */
@Component
public class MomentumStrategy implements BotStrategy {

    /** 추격 주문 가격을 현재 기준가에서 위·아래로 이동시키는 3% = 300BP. */
    private static final long CHASE_PRICE_OFFSET_BP = 300L;

    /**
     * 최근 가격 추세가 임계값을 넘으면 같은 방향으로 추격 주문을 만든다.
     * <p>
     * 구현 순서:
     * <ol>
     *   <li>params에서 lookbackTicks, threshold, size를 읽는다. threshold와 size는
     *       BotStrategy.rateBp로 BP 정수로 바꾸고 허용 범위를 검증한다.
     *   <li>가격 이력에 현재 틱을 포함해 lookbackTicks + 1개가 있는지 확인한다.
     *       부족하면 추세를 만들 수 없으므로 빈 목록을 반환한다.
     *   <li>현재가와 lookback틱 전 가격의 차이를 구한다. 나눗셈 오차 없이 비교하려면
     *       가격차 × 10,000과 과거가격 × thresholdBp를 비교한다.
     *   <li>상승 임계값을 엄격히 초과하면 현재가보다 3% 높은 가격으로 매수한다.
     *       가용 현금의 size 비율을 예산으로 잡고 Money.ptToUnit으로 수량을 계산한다.
     *   <li>하락 임계값보다 엄격히 낮으면 현재가보다 3% 낮은 가격으로 매도한다.
     *       가용 재고의 size 비율을 정수 수량으로 계산한다.
     *   <li>추세가 정확히 ±임계값이거나 계산 수량이 0주면 빈 목록을 반환한다.
     *       실제 주문 제출은 BotEngine이 담당하고 전략은 OrderIntent만 만든다.
     * </ol>
     *
     * @param ctx 현재가·틱 가격 이력·가용 자산·모멘텀 파라미터가 담긴 봇 스냅샷
     * @return 추격 매수 또는 추격 매도 의도 한 건. 관망하면 빈 목록
     */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {

        /*
            1단계: params에서 lookbackTicks, threshold, size를 읽는다.
                  모멘텀 계산에 사용할 관찰 기간·반응 임계값·주문 비중을 읽고 검증한다
         */

        JsonNode params = ctx.params();
        int lookbackTicks = params.required("lookbackTicks").asInt();
        int thresholdBp = BotStrategy.rateBp(params, "threshold");
        int sizeBp = BotStrategy.rateBp(params, "size");

        if (lookbackTicks <= 0) {
            throw new IllegalArgumentException("lookbackTicks must be positive");
        }
        if (thresholdBp <= 0 || thresholdBp >= BotStrategy.BP_DENOMINATOR) {
            throw new IllegalArgumentException("threshold must be in (0, 1)");
        }
        if (sizeBp <= 0 || sizeBp > BotStrategy.BP_DENOMINATOR) {
            throw new IllegalArgumentException("size must be in (0, 1]");
        }

        /*
            2단계: 가격 이력에 현재 틱을 포함해 lookbackTicks + 1개가 있는지 확인한다.
         */
        List<Long> priceHistoryList = ctx.referencePriceHistoryPt();
        if(priceHistoryList.size() < lookbackTicks + 1){
            return List.of();
        }

        /*
            3단계: 현재가와 lookback틱 전 가격의 차이를 구한다.
                  나눗셈 오차 없이 비교하려면 가격차 × 10,000과 과거가격 × thresholdBp를 비교한다.
         */
        long currentPrice = ctx.referencePricePt();
        long lookbackPrice = priceHistoryList.get(
                priceHistoryList.size() - 1 - lookbackTicks);

        long actualChangeComparison =
                (currentPrice - lookbackPrice) * BP_DENOMINATOR;

        long thresholdComparison =
                lookbackPrice * thresholdBp;

        List<OrderIntent> orderIntents = new ArrayList<>();

        if(actualChangeComparison > thresholdComparison) {
            if(ctx.availableBalanceUnit() == 0) return List.of();

            /*
                4단계: 상승 임계값을 엄격히 초과하면 현재가보다 3% 높은 가격으로 매수한다.
             */

            // currentPrice * (1 + 퍼센트)
            long chaseBuyPrice = currentPrice * (BP_DENOMINATOR + CHASE_PRICE_OFFSET_BP) / BP_DENOMINATOR;

            // 가용 현금의 size 비율만 예산으로 잡고, pt 가격을 unit으로 맞춰 수량을 계산한다.
            long buyBudgetUnit = Math.floorDiv(
                    Math.multiplyExact(ctx.availableBalanceUnit(), sizeBp), BP_DENOMINATOR);
            long quantity = Math.floorDiv(buyBudgetUnit, Money.ptToUnit(chaseBuyPrice));
            if (quantity == 0L) {
                return List.of();
            }

            orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.BUY, chaseBuyPrice, quantity));
        }
        else if(actualChangeComparison < -thresholdComparison) {
            if(ctx.availableQuantity() == 0) return List.of();

            /*
                5단계: 하락 임계값보다 엄격히 낮으면 현재가보다 3% 낮은 가격으로 매도한다.
             */

            long chaseSellPrice = currentPrice * (BP_DENOMINATOR - CHASE_PRICE_OFFSET_BP) / BP_DENOMINATOR;

            // 가용 재고의 size 비율을 정수 수량으로 계산한다.
            long quantity = Math.floorDiv(
                    Math.multiplyExact(ctx.availableQuantity(), sizeBp), BP_DENOMINATOR);
            if (quantity == 0L) {
                return List.of();
            }

            orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.SELL, chaseSellPrice, quantity));
        }

        /*
            6단계: 추세가 정확히 ±임계값이거나 계산 수량이 0주면 빈 목록을 반환한다.
         */
        return orderIntents;
    }
}
