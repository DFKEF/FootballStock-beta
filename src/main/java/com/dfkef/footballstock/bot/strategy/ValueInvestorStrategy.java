package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 실적 투자자 (§7.2) — 가격을 펀더멘털에 묶는 닻 역할. 시간이 부족해도 컷하지
 * 않는 사수 대상 전략이다.
 * <p>
 * {@code E[s]}를 최근 실적으로 견실하게 추정해, 공정가 대비 싸면 매수하고
 * 비싸면 매도한다. 민감도는 낮고 투자 지평은 길다.
 */
@Component
@RequiredArgsConstructor
public class ValueInvestorStrategy implements BotStrategy {

    /** 매수 주문가 상한 — 공정가와 비교할 현재가×1.05의 5% = 500BP. */
    private static final long BUY_PRICE_CAP_PREMIUM_BP = 500L;

    /** 매도 주문가 하한 — 공정가와 비교할 현재가×0.95의 5% = 500BP. */
    private static final long SELL_PRICE_FLOOR_DISCOUNT_BP = 500L;

    private final FairValueCalculator fairValueCalculator;

    /**
     * 공정가 대비 현재가가 무시 밴드를 벗어나면 반대 방향으로 주문한다.
     * <p>
     * 구현 순서:
     * <ol>
     *   <li>params에서 margin, size를 읽는다. BotStrategy.rateBp로 BP 정수로 바꾸고
     *       허용 범위를 검증한다.
     *   <li>공정가를 계산한다. ctx.esRelativeMilli()가 null이면 공정가를 계산할 수
     *       없으므로 IllegalStateException으로 명확히 실패시킨다.
     *   <li>무시 밴드를 판정한다. 부동소수점 없이 현재가×10,000과
     *       공정가×(10,000∓marginBp)를 교차 곱셈으로 비교한다. 경계(등호)는 관망이다.
     *   <li>저평가면 주문가 = min(공정가, 현재가×1.05)로 매수한다. 예산은 가용 현금의
     *       size 비율이고, 수량은 주문가×수량+올림수수료가 예산을 넘지 않는 최대 정수다.
     *   <li>고평가면 주문가 = max(공정가, 현재가×0.95)로 매도한다. 수량은 가용
     *       보유량의 size 비율이다.
     *   <li>계산된 수량이 0주면 주문 없이 관망한다. 밴드 안이면 애초에 4·5단계를
     *       건너뛴다.
     * </ol>
     *
     * @param ctx 공정가 계산에 필요한 상장가·E[s]와 현재가·가용 자산·성향 파라미터가
     *            담긴 봇 스냅샷
     * @return 매수 또는 매도 의도 한 건. 관망하면 빈 목록
     */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {

        /*
            1단계: params에서 margin, size를 읽는다.
                  무시 밴드 폭과 주문 크기 비율을 읽고 허용 범위를 검증한다
         */
        JsonNode params = ctx.params();
        int marginBp = BotStrategy.rateBp(params, "margin");
        int sizeBp = BotStrategy.rateBp(params, "size");

        if (marginBp <= 0 || marginBp >= BotStrategy.BP_DENOMINATOR) {
            throw new IllegalArgumentException("margin must be in (0, 1)");
        }
        if (sizeBp <= 0 || sizeBp > BotStrategy.BP_DENOMINATOR) {
            throw new IllegalArgumentException("size must be in (0, 1]");
        }

        /*
            2단계: 공정가를 계산한다.
                  E[s]가 없으면 공정가 자체가 없다는 뜻이므로 임의 기본값 대신 실패시킨다
         */
        Long esRelativeMilli = ctx.esRelativeMilli();
        if (esRelativeMilli == null) {
            throw new IllegalStateException(
                    "esRelativeMilli must not be null. playerId=" + ctx.playerId());
        }
        long fairPricePt = fairValueCalculator.fairPricePt(ctx.listingPricePt(), esRelativeMilli);

        /*
            3단계: 무시 밴드를 판정한다.
                  수수료보다 기대 이익이 클 때만 움직이도록, 공정가에서 margin만큼
                  벗어났는지 본다. 경계(등호)는 관망이다
         */
        long currentPricePt = ctx.referencePricePt();
        long currentPriceComparison = Math.multiplyExact(currentPricePt, BotStrategy.BP_DENOMINATOR);
        boolean underpriced = currentPriceComparison
                < Math.multiplyExact(fairPricePt, BotStrategy.BP_DENOMINATOR - marginBp);
        boolean overpriced = currentPriceComparison
                > Math.multiplyExact(fairPricePt, BotStrategy.BP_DENOMINATOR + marginBp);

        List<OrderIntent> orderIntents = new ArrayList<>();

        if (underpriced) {
            /*
                4단계: 저평가면 주문가 = min(공정가, 현재가×1.05)로 매수한다.
                      공정가보다 비싸게 사지 않으면서, 배정 예산이 감당하는 만큼만 담는다
             */
            long orderPricePt = Math.min(fairPricePt, Math.floorDiv(
                    Math.multiplyExact(currentPricePt, BotStrategy.BP_DENOMINATOR + BUY_PRICE_CAP_PREMIUM_BP),
                    BotStrategy.BP_DENOMINATOR));

            long buyBudgetUnit = Math.floorDiv(
                    Math.multiplyExact(ctx.availableBalanceUnit(), sizeBp), BotStrategy.BP_DENOMINATOR);
            long quantity = Math.floorDiv(
                    Math.multiplyExact(buyBudgetUnit, BotStrategy.BP_DENOMINATOR),
                    Math.multiplyExact(Money.ptToUnit(orderPricePt), BotStrategy.BP_DENOMINATOR + ctx.feeRateBp()));

            if (quantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.BUY, orderPricePt, quantity));
            }
        } else if (overpriced) {
            /*
                5단계: 고평가면 주문가 = max(공정가, 현재가×0.95)로 매도한다.
                      공정가보다 싸게 팔지 않으면서, 보유분의 size 비율만 덜어낸다
             */
            long orderPricePt = Math.max(fairPricePt, Math.floorDiv(
                    Math.multiplyExact(currentPricePt, BotStrategy.BP_DENOMINATOR - SELL_PRICE_FLOOR_DISCOUNT_BP),
                    BotStrategy.BP_DENOMINATOR));

            long quantity = Math.floorDiv(
                    Math.multiplyExact(ctx.availableQuantity(), sizeBp), BotStrategy.BP_DENOMINATOR);

            if (quantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.SELL, orderPricePt, quantity));
            }
        }

        /*
            6단계: 계산된 수량이 0주면 주문 없이 관망한다.
                  실제 주문 제출은 BotEngine이 담당하고 전략은 OrderIntent만 만든다
         */
        return orderIntents;
    }
}
