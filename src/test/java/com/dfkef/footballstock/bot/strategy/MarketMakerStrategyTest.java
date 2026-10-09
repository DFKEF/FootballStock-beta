package com.dfkef.footballstock.bot.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * {@link MarketMakerStrategy} 검증 — 기준가 ±halfSpread 양방향 호가, 재고 치우침 스큐,
 * 자산 한도 안에서만 수량 (BOT-DESIGN §2.4, D44: 유동성을 "보증"하지 않고 "보완"한다).
 * <p>
 * <b>검증하는 케이스</b> (BOT-DESIGN §2.4, §3 시드 mm_1: halfSpread 0.6%·quoteSize 30·
 * targetInventory 3,000·maxInventory 3,000·skewFactor 0.02·maxAbsSkew 0.02). 각 테스트의
 * 손계산은 그 테스트의 주석에 둔다:
 * <ul>
 *   <li>스큐 0 양방향 호가: 재고 = targetInventory면 skew = 0.
 *       손계산 예 — 기준가 10,000pt → BUY @ 10,000×(1−0.006) = 9,940pt,
 *       SELL @ 10,000×(1+0.006) = 10,060pt, 양쪽 수량 quoteSize 30주
 *   <li>재고 부족 스큐: 재고 2,000·target 3,000 → rawSkew = (2,000−3,000)÷3,000×0.02
 *       ≈ −0.00667 → 호가 전체가 위로 이동 (BUY ≈ 10,006pt / SELL ≈ 10,126pt) —
 *       비싸게 사서라도 재고를 되채우는 방향
 *   <li>스큐 클램프: skewFactor를 잘못 키워 rawSkew가 ±maxAbsSkew(0.02)를 넘으면
 *       ±0.02로 잘라야 한다 — 가격 밴드 ±30% 밖 호가로 전부 거절되는 사고 방지 (§3 주의)
 *   <li>수량 클램프: 매수수량 = min(quoteSize, 현금으로 살 수 있는 수량 — 수수료 포함),
 *       매도수량 = min(quoteSize, 재고−예약재고). 가용 재고 10주면 매도는 10주만
 *   <li>한쪽 생략: 수량이 0인 방향, 또는 체결 시 재고가 maxInventory를 넘게 되는
 *       방향은 호가 자체를 생략 — "보증"이 아니라 "보완" (D44)
 *   <li>상장 직후 매도 전용: 재고가 maxInventory에 꽉 차 있으면 매수 방향이 자동
 *       생략되어 SELL 한 건만 나온다 (MarketMakerStrategy javadoc)
 * </ul>
 * <p>
 * HIGH/LOW 강도의 수량 축소는 엔진 계층({@code intensityPolicy.scale},
 * PLAYER-EXCHANGE-DESIGN §7.2)이 담당하므로 이 전략 테스트의 범위 밖이다.
 */
class MarketMakerStrategyTest {

    @org.junit.jupiter.api.Nested
    class PersistentPriceSchedule {
        private final MarketMakerOrderPlanCalculator calculator = new MarketMakerOrderPlanCalculator();
        private final com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceScheduleSettings profile =
                calculator.calculateInitialPriceSettings(6_000L);

        @Test
        void roundsListingSettingsAndUsesFloorDivisionAcrossNegativeCoordinates() {
            assertEquals(30L, profile.stepQuantity());
            assertEquals(36L, profile.halfSpreadPt());
            assertEquals(60L, profile.stepPt());
            assertEquals(72L, profile.gapPt());
            assertEquals(5_976L, calculator.askPricePt(profile, -1L));
            assertEquals(5_976L, calculator.askPricePt(profile, -30L));
            assertEquals(5_916L, calculator.askPricePt(profile, -31L));
            assertEquals(6_036L, calculator.askPricePt(profile, 29L));
            assertEquals(6_096L, calculator.askPricePt(profile, 30L));
            var small = calculator.calculateInitialPriceSettings(1L);
            assertEquals(1L, small.halfSpreadPt());
            assertEquals(1L, small.stepPt());
        }

        @Test
        void groupsOnlyRemainingSharesAndClampsAskAndBidFloors() {
            var sell = calculator.sellLevels(profile, 1L, 31L);
            assertEquals(java.util.List.of(
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel(6_036L, 29L),
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel(6_096L, 2L)), sell);
            var buy = calculator.buyLevels(profile, 1L, 31L);
            assertEquals(java.util.List.of(
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel(5_964L, 1L),
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel(5_904L, 30L)), buy);
            assertEquals(java.util.List.of(
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel(73L, 31L)),
                    calculator.sellLevels(profile, -10_000L, 31L));
            assertEquals(java.util.List.of(
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel(1L, 31L)),
                    calculator.buyLevels(profile, -10_000L, 31L));
        }

        @Test
        void reusesExactRestingQuotesAndStopsAtCashOrBandBoundary() {
            var quotes = java.util.List.of(
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.ExistingOrder(
                            1L, OrderSide.SELL, 6_036L, 30L, 0L, true),
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.ExistingOrder(
                            2L, OrderSide.BUY, 5_904L, 1L, 5_918_760L, true));
            var input = new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.OrderPlanInput(
                    profile, 0L, 5_904L, 6_036L, 25, 5_918_760L, 30L, 1L, quotes);
            var plan = calculator.plan(input);
            assertEquals(java.util.List.of(1L, 2L), plan.keepOrderIdList());
            assertTrue(plan.cancelOrderIdList().isEmpty());
            assertTrue(plan.newSellList().isEmpty());
            assertTrue(plan.newBuyList().isEmpty());
            assertEquals(plan, calculator.plan(input));

            var limited = calculator.plan(new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.OrderPlanInput(
                    profile, 0L, 5_904L, 6_036L, 25, 5_918_759L, 31L, 1L, java.util.List.of()));
            assertEquals(java.util.List.of(
                    new com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel(6_036L, 30L)),
                    limited.newSellList());
            assertTrue(limited.newBuyList().isEmpty());
            // 첫 단계는 게시됐고 다음 단계만 상한 밖이면, 근접 호가 공백 원인은 없다.
            assertNull(limited.sellReason());
            assertEquals(com.dfkef.footballstock.bot.domain.MarketMakerOrderBlockReason.INSUFFICIENT_CASH,
                    limited.buyReason());
        }
    }

    private static final long BOT_MEMBER_ID = 45L;

    /** §3 시드 mm_1: halfSpread 0.6% · quoteSize 30 · targetInventory 3,000 · maxInventory 3,000 · skewFactor 2% · maxAbsSkew 2%. */
    private static final JsonNode MM_1_PARAMS = mmParams(0.006, 30, 3_000, 3_000, 0.02, 0.02);

    private final MarketMakerStrategy strategy = new MarketMakerStrategy();

    private static JsonNode mmParams(
            double halfSpread, long quoteSize, long targetInventory, long maxInventory,
            double skewFactor, double maxAbsSkew
    ) {
        return new ObjectMapper().createObjectNode()
                .put("halfSpread", halfSpread)
                .put("quoteSize", quoteSize)
                .put("targetInventory", targetInventory)
                .put("maxInventory", maxInventory)
                .put("skewFactor", skewFactor)
                .put("maxAbsSkew", maxAbsSkew);
    }

    /** BotContext에 필드가 추가되면 이 헬퍼만 고치면 된다. */
    private static BotContext contextWith(
            long referencePricePt,
            long availableBalanceUnit,
            long availableQuantity,
            int feeRateBp,
            JsonNode params,
            List<BotVisibleEvent> events
    ) {
        return new BotContext(
                BOT_MEMBER_ID, 0L, referencePricePt, List.of(), 0L, null,
                availableBalanceUnit, availableQuantity, feeRateBp, params,
                null, null, null, 7_500, 6_000, events, null, null);
    }

    private static BotVisibleEvent eventOf(EventType type) {
        return new BotVisibleEvent(0L, type, null, null, null, null);
    }

    @Test
    @DisplayName("기준가를 알 수 없으면 호가를 내지 않는다 — null이 아니라 빈 리스트")
    void noReferencePriceMeansNoQuotes() {
        // §2.4 기준가 = 최근 체결가, 없으면 상장가. 0 이하면 호가를 지어내면 안 된다
        BotContext ctx = contextWith(0L, 400_000_000L, 1_500L, 0, MM_1_PARAMS, List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertNotNull(intents);
        assertTrue(intents.isEmpty());
    }

    @Test
    @DisplayName("스큐 0이면 양방향 호가 — 재고가 targetInventory와 같을 때")
    void balancedInventoryQuotesBothSides() {
        // 재고가 target 1,500과 같아 skew 0 → BUY 9,940pt / SELL 10,060pt
        // 살 수 있는 40주보다 quoteSize 30이 작아 양쪽 30주
        BotContext ctx = contextWith(
                10_000L, 400_000_000L, 1_500L, 0,
                mmParams(0.006, 30, 1_500, 3_000, 0.02, 0.02),
                List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertEquals(List.of(
                new OrderIntent(0L, OrderSide.BUY, 9_940L, 30L),
                new OrderIntent(0L, OrderSide.SELL, 10_060L, 30L)
        ), intents);
    }

    @Test
    @DisplayName("재고가 target보다 적으면 스큐가 호가 전체를 위로 밀어 비싸게라도 되채운다")
    void understockedInventorySkewsQuotesUp() {
        // 재고 2,000이 target 3,000보다 적어 skew −66BP → BUY 10,006pt / SELL 10,126pt
        // 살 수 있는 39주·잔여 1,000주보다 quoteSize 30이 작아 양쪽 30주
        BotContext ctx = contextWith(10_000L, 400_000_000L, 2_000L, 0, MM_1_PARAMS, List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertEquals(List.of(
                new OrderIntent(0L, OrderSide.BUY, 10_006L, 30L),
                new OrderIntent(0L, OrderSide.SELL, 10_126L, 30L)
        ), intents);
    }

    @Test
    @DisplayName("skewFactor가 커도 maxAbsSkew로 잘라 밴드 밖 호가를 막는다")
    void skewIsClampedByMaxAbsSkew() {
        // skewFactor 0.5면 rawSkew −1,666BP지만 maxAbsSkew가 −200BP로 자른다
        // 잘린 값으로 BUY 10,140pt / SELL 10,260pt
        BotContext ctx = contextWith(
                10_000L, 400_000_000L, 2_000L, 0,
                mmParams(0.006, 30, 3_000, 3_000, 0.5, 0.02),
                List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertEquals(List.of(
                new OrderIntent(0L, OrderSide.BUY, 10_140L, 30L),
                new OrderIntent(0L, OrderSide.SELL, 10_260L, 30L)
        ), intents);
    }

    @Test
    @DisplayName("상장 직후에는 재고가 maxInventory에 꽉 차 매수 방향이 자동 생략된다 — 매도 전용")
    void fullInventoryIsSellOnly() {
        // 재고가 maxInventory에 꽉 차 매수 잔여가 0주라 매수 호가는 생략된다
        // SELL 10,060pt × 30주만 나간다
        BotContext ctx = contextWith(10_000L, 50_000_000L, 3_000L, 0, MM_1_PARAMS, List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertEquals(List.of(new OrderIntent(0L, OrderSide.SELL, 10_060L, 30L)), intents);
    }

    @Test
    @DisplayName("재고가 quoteSize보다 적으면 매도수량이 재고로 클램프된다")
    void sellQuantityClampedByLowInventory() {
        // 재고 10주면 skew −199BP → BUY 10,139pt / SELL 10,259pt
        // 매도수량은 quoteSize 30이 아니라 재고 10주로 잘린다
        BotContext ctx = contextWith(10_000L, 400_000_000L, 10L, 0, MM_1_PARAMS, List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertEquals(List.of(
                new OrderIntent(0L, OrderSide.BUY, 10_139L, 30L),
                new OrderIntent(0L, OrderSide.SELL, 10_259L, 10L)
        ), intents);
    }

    @Test
    @DisplayName("내림 계산으로 매수가·매도가가 같아지면 매도가를 1pt 벌린다 (29번)")
    void overlappingPricesAreSeparatedByOnePoint() {
        // 기준가 70pt에서는 내림 때문에 매수가·매도가가 둘 다 70pt가 된다
        // 겹치지 않도록 매도가만 71pt로 1pt 벌린다
        BotContext ctx = contextWith(70L, 400_000_000L, 1_995L, 0, MM_1_PARAMS, List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertEquals(List.of(
                new OrderIntent(0L, OrderSide.BUY, 70L, 30L),
                new OrderIntent(0L, OrderSide.SELL, 71L, 30L)
        ), intents);
    }

    @Test
    @DisplayName("현금이 부족하면 매수 호가를 생략하고 매도 호가만 낸다")
    void insufficientCashOmitsBuySide() {
        // 현금 5,000,000unit으로는 9,940pt짜리 1주도 못 사 매수 호가를 생략한다
        // 매도만 10,060pt × 30주
        BotContext ctx = contextWith(
                10_000L, 5_000_000L, 1_500L, 0,
                mmParams(0.006, 30, 1_500, 3_000, 0.02, 0.02),
                List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertEquals(List.of(new OrderIntent(0L, OrderSide.SELL, 10_060L, 30L)), intents);
    }

    @Test
    @DisplayName("이벤트는 호가에 영향을 주지 않는다 — MM은 가격 방향 의견이 없다 (BOT-DESIGN §2.4)")
    void ignoresEvents() {
        // §2.4 "보는 것: 현재가와 자기 재고·현금뿐" — 골·부상이 보여도 호가 공식은 그대로
        BotContext withEvents = contextWith(10_000L, 400_000_000L, 1_500L, 0,
                mmParams(0.006, 30, 1_500, 3_000, 0.02, 0.02),
                List.of(eventOf(EventType.GOAL), eventOf(EventType.INJURY)));
        BotContext withoutEvents = contextWith(10_000L, 400_000_000L, 1_500L, 0,
                mmParams(0.006, 30, 1_500, 3_000, 0.02, 0.02),
                List.of());

        assertEquals(strategy.evaluate(withoutEvents).newOrders(), strategy.evaluate(withEvents).newOrders());
    }

    @Test
    @DisplayName("MM 파라미터가 허용 범위를 벗어나면 실패한다")
    void rejectsOutOfRangeParameters() {
        List<BotContext> invalidContextList = List.of(
                contextWith(10_000L, 400_000_000L, 1_500L, 0,
                        mmParams(0.0, 30, 1_500, 3_000, 0.02, 0.02), List.of()),
                contextWith(10_000L, 400_000_000L, 1_500L, 0,
                        mmParams(1.0, 30, 1_500, 3_000, 0.02, 0.02), List.of()),
                contextWith(10_000L, 400_000_000L, 1_500L, 0,
                        mmParams(0.006, 0, 1_500, 3_000, 0.02, 0.02), List.of()),
                contextWith(10_000L, 400_000_000L, 1_500L, 0,
                        mmParams(0.006, 30, 1_500, 0, 0.02, 0.02), List.of()),
                contextWith(10_000L, 400_000_000L, 1_500L, 0,
                        mmParams(0.006, 30, 3_001, 3_000, 0.02, 0.02), List.of()),
                contextWith(10_000L, 400_000_000L, 1_500L, 0,
                        mmParams(0.006, 30, 1_500, 3_000, -0.01, 0.02), List.of()),
                contextWith(10_000L, 400_000_000L, 1_500L, 0,
                        mmParams(0.006, 30, 1_500, 3_000, 0.02, -0.01), List.of())
        );

        invalidContextList.forEach(context -> assertThrows(
                IllegalArgumentException.class,
                () -> strategy.evaluate(context).newOrders()
        ));
    }
}
