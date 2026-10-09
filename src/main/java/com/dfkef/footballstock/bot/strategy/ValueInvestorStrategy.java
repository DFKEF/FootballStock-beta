package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.ValueCycleType;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.service.ValueTradingCycleService;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 실적 투자자 (§7.2) — 가격을 펀더멘털에 묶는 닻 역할. 시간이 부족해도 컷하지
 * 않는 사수 대상 전략이다.
 * <p>
 * {@code E[s]}를 최근 실적으로 견실하게 추정해, 공정가 대비 싸면 매수하고
 * 비싸면 매도한다. 민감도는 낮고 투자 지평은 길다.
 * <p>
 * E[s]는 이 전략이 계산하지 않는다. {@code BotContextFactory}가 정산 경기·뉴스 이력으로 fold해 {@code BotContext.esRelativeMilli}로 넘긴다.
 * <p>
 * 회차를 유지하는 종목은 같은 전략 진입점에서 전망과 회차를 판단한다.
 */
@Component
public class ValueInvestorStrategy implements BotStrategy {

    /** 매수 주문가 상한 — 공정가와 비교할 현재가×1.05의 5% = 500BP. */
    private static final long BUY_PRICE_CAP_PREMIUM_BP = 500L;

    /** 매도 주문가 하한 — 공정가와 비교할 현재가×0.95의 5% = 500BP. */
    private static final long SELL_PRICE_FLOOR_DISCOUNT_BP = 500L;

    private final FairValueCalculator fairValueCalculator;
    // ValueTradingCycleService가 이 전략을 주입받으므로, 순환 주입을 피하려고 필요할 때 꺼낸다.
    private final ObjectProvider<ValueTradingCycleService> valueTradingCycleServiceProvider;

    /** 스프링이 쓰는 생성자. 회차 판단을 맡길 서비스를 함께 받는다. */
    @Autowired
    public ValueInvestorStrategy(FairValueCalculator fairValueCalculator,
                                 ObjectProvider<ValueTradingCycleService> valueTradingCycleServiceProvider) {
        this.fairValueCalculator = fairValueCalculator;
        this.valueTradingCycleServiceProvider = valueTradingCycleServiceProvider;
    }

    /** 회차 서비스 없이 {@code evaluate(ctx)}와 회차 신호 계산만 쓰는 생성자. 지속 주문 메서드를 부르면 NPE가 난다. */
    public ValueInvestorStrategy(FairValueCalculator fairValueCalculator) {
        this(fairValueCalculator, null);
    }

    /** 이번 틱에 전망이 만들어진 봇이면 회차 흐름을 쓴다. VALUE 봇은 {@code loadForecasts}가 항상 전망을 만든다. */
    @Override
    public boolean managesOrders(boolean hasLadderState, Forecast forecast) {
        return forecast != null;
    }

    /** Value 차례의 한 틱 — {@code ValueTradingCycleService.evaluate}에 회차 판단과 주문을 맡긴다. */
    @Override
    public void manageOrders(BotConfig bot, Forecast forecast, long quantityPercent) {
        valueTradingCycleServiceProvider.getObject().evaluate(bot, forecast, quantityPercent);
    }

    /** LOW 종목에서 주식이 0이 된 봇을 {@code ValueTradingCycleService.retire}로 은퇴시킨다. */
    @Override
    public void retire(BotConfig bot) {
        valueTradingCycleServiceProvider.getObject().retire(bot);
    }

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
    public Decision evaluate(BotContext ctx) {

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
        return Decision.orders(orderIntents);
    }

    /*
        Value 회차 판단 (BOT-DESIGN §7.3, FORMULAS §9.1).
        실제 최우선 반대 호가·평가가 F·접수 밴드만 받는 순수 계산이다. 회차 상태와 주문 제출은
        ValueTradingCycleService가 선수 락 아래에서 맡는다.
     */

    /** 매수 회차 기준 90% = 9,000bp. */
    public static final long CYCLE_BUY_THRESHOLD_BP = 9_000L;

    /** 부분 매도 회차 기준 125% = 12,500bp. */
    public static final long CYCLE_PARTIAL_SELL_THRESHOLD_BP = 12_500L;

    /** 전량 매도 회차 기준 150% = 15,000bp. */
    public static final long CYCLE_FULL_SELL_THRESHOLD_BP = 15_000L;

    /** 매수 회차 예산 = 시작 가용 현금의 10% = 1,000bp. */
    private static final long CYCLE_BUY_BUDGET_BP = 1_000L;

    /** 부분 매도 목표 = 시작 총보유량의 25% = 2,500bp. */
    private static final long CYCLE_PARTIAL_SELL_TARGET_BP = 2_500L;

    /**
     * 실제 최우선 매수호가로 매도 회차 종류를 고른다. 전량 매도가 부분 매도보다 우선이다.
     * <p>
     * F=0이면 양수 매수호가가 있을 때 전량 매도만 판단한다. 비교는 정수 교차곱이다.
     *
     * @param fairValuePt 평가가 F(pt)
     * @param bestBidPt 자기 주문을 뺀 최우선 매수호가. 없으면 {@code null}
     * @return 시작할 매도 회차 종류, 조건이 없으면 {@code null}
     */
    public ValueCycleType sellSignal(long fairValuePt, Long bestBidPt) {
        if (bestBidPt == null || bestBidPt <= 0L) {
            return null;
        }
        if (fairValuePt == 0L) {
            return ValueCycleType.FULL_SELL;
        }
        long bidComparison = Math.multiplyExact(bestBidPt, BotStrategy.BP_DENOMINATOR);
        if (bidComparison >= Math.multiplyExact(fairValuePt, CYCLE_FULL_SELL_THRESHOLD_BP)) {
            return ValueCycleType.FULL_SELL;
        }
        if (bidComparison >= Math.multiplyExact(fairValuePt, CYCLE_PARTIAL_SELL_THRESHOLD_BP)) {
            return ValueCycleType.PARTIAL_SELL;
        }
        return null;
    }

    /**
     * 실제 최우선 매도호가가 {@code 0.90F} 이하인지 본다. F=0이면 매수하지 않는다.
     *
     * @param fairValuePt 평가가 F(pt)
     * @param bestAskPt 자기 주문을 뺀 최우선 매도호가. 없으면 {@code null}
     * @return 매수 회차 조건이면 참
     */
    public boolean buySignal(long fairValuePt, Long bestAskPt) {
        return fairValuePt > 0L && bestAskPt != null
                && Math.multiplyExact(bestAskPt, BotStrategy.BP_DENOMINATOR)
                <= Math.multiplyExact(fairValuePt, CYCLE_BUY_THRESHOLD_BP);
    }

    /**
     * 매수 지정가 = {@code min(floor(F × 0.90), U)}. 결과가 L 미만이거나 1 미만이면 호출부가 보류한다.
     *
     * @param fairValuePt 평가가 F(pt)
     * @param bandUpperPt 접수 밴드 상한 U
     * @return 매수 지정가(pt)
     */
    public long cycleBuyLimitPt(long fairValuePt, long bandUpperPt) {
        return Math.min(Math.floorDiv(Math.multiplyExact(fairValuePt, CYCLE_BUY_THRESHOLD_BP),
                BotStrategy.BP_DENOMINATOR), bandUpperPt);
    }

    /**
     * 매도 지정가 = {@code max(ceil(F × 기준), L, 1)}. 결과가 U보다 크면 호출부가 보류한다.
     *
     * @param fairValuePt 평가가 F(pt)
     * @param thresholdBp 부분 매도 12,500 또는 전량 매도 15,000
     * @param bandLowerPt 접수 밴드 하한 L
     * @return 매도 지정가(pt)
     */
    public long cycleSellLimitPt(long fairValuePt, long thresholdBp, long bandLowerPt) {
        return Math.max(Math.max(Math.ceilDiv(Math.multiplyExact(fairValuePt, thresholdBp),
                BotStrategy.BP_DENOMINATOR), bandLowerPt), 1L);
    }

    /**
     * 매수 회차 시작 예산 = 가용 현금 × 10% × 강도 비율. HIGH는 100%, LOW는 {@code bot_low_quantity_percent}다.
     *
     * @param availableBalanceUnit 예약되지 않은 현금(unit)
     * @param intensityPercent 강도 비율(%)
     * @return 회차 예산(unit)
     */
    public long cycleBuyBudgetUnit(long availableBalanceUnit, long intensityPercent) {
        return Math.floorDiv(
                Math.multiplyExact(Math.multiplyExact(availableBalanceUnit, CYCLE_BUY_BUDGET_BP), intensityPercent),
                Math.multiplyExact(BotStrategy.BP_DENOMINATOR, 100L));
    }

    /**
     * 남은 예산 안에서 지정가·올림 수수료를 포함해 살 수 있는 최대 수량. 0이면 주문하지 않는다.
     *
     * @param limitPt 매수 지정가(pt)
     * @param remainingBudgetUnit 남은 회차 예산(unit)
     * @param feeRateBp 수수료율(bp)
     * @return 매수 수량
     */
    public long cycleBuyQuantity(long limitPt, long remainingBudgetUnit, int feeRateBp) {
        if (limitPt <= 0L || remainingBudgetUnit <= 0L) {
            return 0L;
        }
        long quantity = Math.floorDiv(
                Math.multiplyExact(remainingBudgetUnit, BotStrategy.BP_DENOMINATOR),
                Math.multiplyExact(Money.ptToUnit(limitPt), BotStrategy.BP_DENOMINATOR + feeRateBp));
        // 올림 수수료로 1unit 넘칠 수 있어 예산 안으로 들어올 때까지 줄인다.
        while (quantity > 0L && buyReservationUnit(limitPt, quantity, feeRateBp) > remainingBudgetUnit) {
            quantity--;
        }
        return quantity;
    }

    /**
     * 부분 매도 목표 = 시작 총보유량(예약 포함)의 25% 내림, 최소 1주. 보유 0이면 0이다.
     *
     * @param totalQuantity 시작 총보유량
     * @return 목표 수량
     */
    public long partialSellTargetQuantity(long totalQuantity) {
        if (totalQuantity <= 0L) {
            return 0L;
        }
        return Math.max(1L, Math.floorDiv(
                Math.multiplyExact(totalQuantity, CYCLE_PARTIAL_SELL_TARGET_BP), BotStrategy.BP_DENOMINATOR));
    }

    /** 매수 예약 금액 = 지정가 × 수량(unit) + 올림 수수료. {@code OrderService}의 예약식과 같다. */
    private long buyReservationUnit(long limitPt, long quantity, int feeRateBp) {
        long amountUnit = Money.ptToUnit(Math.multiplyExact(limitPt, quantity));
        return Math.addExact(amountUnit, Money.feeCeilUnit(amountUnit, feeRateBp));
    }
}
