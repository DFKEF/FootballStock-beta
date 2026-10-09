package com.dfkef.footballstock.bot.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * {@link ValueInvestorStrategy} 검증 — 공정가 대비 싸면 매수, 비싸면 매도, 밴드 안이면 관망 (BOT-DESIGN §2.1).
 * <p>
 * 실제 {@link FairValueCalculator}로 공정가를 계산해 검증한다. 고정값은 문서의 홀란드 예시
 * (상장가 20,000pt, E[s] 1,080 → 공정가 21,600pt, BOT-DESIGN §1 공식 ③·§5 표)를 그대로 쓴다.
 * <p>
 * <b>검증하는 케이스</b> (BOT-DESIGN §2.1·§3):
 * <ul>
 *   <li>저평가 매수: 현재가 &lt; fair×(1−margin) → BUY @ min(fair, 현재가×1.05).
 *       손계산 예 — fair 21,600pt·margin 2%면 21,600×0.98 = 21,168pt 미만에서 매수.
 *       현재가 20,000pt일 때 호가는 min(21,600, 20,000×1.05=21,000) = 21,000pt
 *   <li>고평가 매도: 현재가 &gt; fair×(1+margin) → SELL @ max(fair, 현재가×0.95).
 *       손계산 예 — 21,600×1.02 = 22,032pt 초과에서 매도.
 *       현재가 23,000pt일 때 호가는 max(21,600, 23,000×0.95=21,850) = 21,850pt
 *   <li>무시 밴드: 공정가 ±margin 안이면 관망 — 경계값(정확히 fair×(1±margin))은
 *       부등호가 엄격(&lt;, &gt;)이므로 관망 쪽
 *   <li>수량 = 가용 예산 ÷ 현재가 × size — 정본은 §2.1 "매수·매도 수량 정본"이라
 *       매수는 주문가×수량+올림수수료 ≤ 예산을 만족하는 최대 정수다.
 *       잔액 0이면 매수 의도 없음 → 빈 결과
 *   <li>성향 3종(보수 margin 3% / 중간 2% / 공격 1%, BOT-DESIGN §3 표) 파라미터라이즈
 * </ul>
 * HIGH/LOW 강도의 수량 축소는 엔진 계층({@code intensityPolicy.scale},
 * PLAYER-EXCHANGE-DESIGN §7.2)이 담당하므로 이 전략 테스트의 범위 밖이다.
 */
class ValueInvestorStrategyTest {

    @org.junit.jupiter.api.Nested
    class PersistentForecast {
        private final ValueForecastCalculator calculator = new ValueForecastCalculator();

        @Test
        void derivesParticipationAndDividendInTheirStoredUnits() {
            assertEquals(850_000L, calculator.initialParticipationPpm(45, 40, 10, 20));
            org.junit.jupiter.api.Assertions.assertNull(calculator.initialParticipationPpm(null, 40, 10, 20));
            org.junit.jupiter.api.Assertions.assertNull(calculator.initialParticipationPpm(40, 0, 10, 20));
            assertEquals(2_000L, calculator.initialPlayingDividendUnit(100L, 10_000L, 500_000L));
            assertEquals(1_234L, calculator.observedPlayingDividendUnit(12_345L, 100L));
            assertEquals(1_000L, calculator.expectedDividendUnit(500_000L, 2_000L));
            assertEquals(500L, calculator.fairValuePt(1_000L, 20));
        }

        @Test
        void foldsInFixtureOrderAndReplacesCorrectedObservation() {
            var kickoff = java.time.Instant.parse("2026-08-01T00:00:00Z");
            var appeared = new com.dfkef.footballstock.bot.dto.ValueForecastData.Observation(1L, kickoff, 90, 20_000L);
            var absent = new com.dfkef.footballstock.bot.dto.ValueForecastData.Observation(2L, kickoff, 0, 0L);
            var result = calculator.fold(500_000L, 1_000L, 100L,
                    java.util.List.of(absent, appeared), 2_000, 2_000);
            assertEquals(480_000L, result.participationPpm());
            assertEquals(1_200L, result.playingDividendUnit());
            assertEquals(576L, result.expectedDividendUnit());
            assertEquals(288L, result.fairValuePt());
            assertEquals(2, result.observedFixtureCount());
            assertEquals(2L, result.lastFixtureId());
            assertEquals(result, calculator.fold(500_000L, 1_000L, 100L,
                    java.util.List.of(appeared, absent), 2_000, 2_000));

            var correction = new com.dfkef.footballstock.bot.dto.ValueForecastData.Observation(1L, kickoff, 90, 10_000L);
            var corrected = calculator.fold(500_000L, 1_000L, 100L,
                    java.util.List.of(correction, absent), 2_000, 2_000);
            assertEquals(1_000L, corrected.playingDividendUnit());
            assertEquals(480L, corrected.expectedDividendUnit());
            assertEquals(2, corrected.observedFixtureCount());
        }

        @Test
        void missingBaselineWaitsAndZeroBaselineInitializesOnceAtFirstAppearance() {
            var kickoff = java.time.Instant.parse("2026-08-01T00:00:00Z");
            var absent = new com.dfkef.footballstock.bot.dto.ValueForecastData.Observation(1L, kickoff, 0, 0L);
            var appeared = new com.dfkef.footballstock.bot.dto.ValueForecastData.Observation(2L, kickoff.plusSeconds(1), 90, 20_000L);
            org.junit.jupiter.api.Assertions.assertFalse(calculator.fold(null, null, 100L, java.util.List.of(appeared), 2_000, 2_000).ready());
            org.junit.jupiter.api.Assertions.assertFalse(calculator.fold(0L, null, 100L, java.util.List.of(absent), 2_000, 2_000).ready());
            var recovered = calculator.fold(0L, null, 100L,
                    java.util.List.of(appeared, absent), 2_000, 2_000);
            assertEquals(200_000L, recovered.participationPpm());
            assertEquals(2_000L, recovered.playingDividendUnit());
            assertEquals(400L, recovered.expectedDividendUnit());
            assertEquals(200L, recovered.fairValuePt());
        }
    }

    private static final long BOT_MEMBER_ID = 42L;
    private static final long PLAYER_ID = 7L;
    private static final long LISTING_PRICE_PT = 20_000L;
    private static final Long ES_RELATIVE_MILLI = 1_080L;
    private static final double DEFAULT_MARGIN = 0.02;
    private static final double DEFAULT_SIZE = 0.10;

    private final FairValueCalculator fairValueCalculator = new FairValueCalculator();
    private final ValueInvestorStrategy strategy = new ValueInvestorStrategy(fairValueCalculator);

    @Test
    @DisplayName("저평가면 min(공정가, 현재가×1.05)로 매수한다 (BOT-DESIGN §2.1)")
    void buysWhenUnderpriced() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 20_000L, 420_000_000L, 0L, 0, ES_RELATIVE_MILLI);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 21_000L, 2L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @Test
    @DisplayName("수수료가 있으면 올림 수수료만큼 살 수 있는 수량이 줄어든다")
    void feeReducesBuyQuantity() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 20_000L, 420_000_000L, 0L, 25, ES_RELATIVE_MILLI);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 21_000L, 1L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @Test
    @DisplayName("고평가면 max(공정가, 현재가×0.95)로 매도한다 (BOT-DESIGN §2.1)")
    void sellsWhenOverpriced() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 23_000L, 0L, 40L, 0, ES_RELATIVE_MILLI);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 21_850L, 4L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @Test
    @DisplayName("무시 밴드 안이면 관망 — null이 아니라 빈 리스트 (BotStrategy 계약)")
    void noActionReturnsEmptyListNotNull() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 21_600L, 420_000_000L, 40L, 0, ES_RELATIVE_MILLI);

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        assertNotNull(intents);
        assertTrue(intents.isEmpty());
    }

    @Test
    @DisplayName("밴드 경계값은 부등호가 엄격해 관망이다 (2026-08-17 확정, 12번)")
    void bandBoundaryStaysNeutral() {
        BotContext buyBoundary = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 21_168L, 420_000_000L, 40L, 0, ES_RELATIVE_MILLI);
        BotContext sellBoundary = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 22_032L, 420_000_000L, 40L, 0, ES_RELATIVE_MILLI);

        assertTrue(strategy.evaluate(buyBoundary).newOrders().isEmpty());
        assertTrue(strategy.evaluate(sellBoundary).newOrders().isEmpty());
    }

    @ParameterizedTest(name = "margin={0} → 매수 여부={1}")
    @CsvSource({
            "0.01, true",
            "0.02, true",
            "0.03, false"
    })
    @DisplayName("성향 3종 — 공격·중간은 매수, 보수는 관망 (BOT-DESIGN §3)")
    void dispositionMarginDeterminesAction(double margin, boolean expectBuy) {
        BotContext ctx = contextWith(
                margin, DEFAULT_SIZE, 21_000L, 420_000_000L, 0L, 0, ES_RELATIVE_MILLI);

        List<OrderIntent> intents = strategy.evaluate(ctx).newOrders();

        if (expectBuy) {
            assertEquals(List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 21_600L, 1L)), intents);
        } else {
            assertTrue(intents.isEmpty());
        }
    }

    @Test
    @DisplayName("가용 현금이 0이면 저평가라도 매수하지 않는다")
    void zeroBalanceMeansNoBuy() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 20_000L, 0L, 0L, 0, ES_RELATIVE_MILLI);

        assertTrue(strategy.evaluate(ctx).newOrders().isEmpty());
    }

    @Test
    @DisplayName("가용 보유량이 0이면 고평가라도 매도하지 않는다")
    void zeroQuantityMeansNoSell() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 23_000L, 0L, 0L, 0, ES_RELATIVE_MILLI);

        assertTrue(strategy.evaluate(ctx).newOrders().isEmpty());
    }

    @Test
    @DisplayName("예산이 1주 값에 못 미치면 수량이 0주라 관망한다")
    void budgetBelowOneShareMeansNoOrder() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 20_000L, 209_000_000L, 0L, 0, ES_RELATIVE_MILLI);

        assertTrue(strategy.evaluate(ctx).newOrders().isEmpty());
    }

    @Test
    @DisplayName("소문·옐로카드만 보이면 관망 — 실적봇의 무시 목록 (BOT-DESIGN §2.1)")
    void ignoresRumorsAndYellowCards() {
        // §2.1 "무시: 가격 추세, 소문, 옐로카드" — §1 공식 ④에서도 실적봇 열은
        // TRANSFER_RUMOR ×1.00, 옐로카드 ×1.00. 이 이벤트만으로는 주문이 나오면 안 된다
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 21_600L, 420_000_000L, 40L, 0, ES_RELATIVE_MILLI,
                List.of(eventOf(EventType.TRANSFER_RUMOR), eventOf(EventType.YELLOW_CARD)));

        assertTrue(strategy.evaluate(ctx).newOrders().isEmpty());
    }

    @Test
    @DisplayName("E[s]가 없으면 공정가를 계산할 수 없어 명확히 실패한다")
    void missingEsRelativeMilliFailsFast() {
        BotContext ctx = contextWith(
                DEFAULT_MARGIN, DEFAULT_SIZE, 20_000L, 420_000_000L, 0L, 0, null);

        assertThrows(IllegalStateException.class, () -> strategy.evaluate(ctx).newOrders());
    }

    @Test
    @DisplayName("margin·size가 허용 범위를 벗어나면 실패한다")
    void rejectsOutOfRangeParameters() {
        List<BotContext> invalidContextList = List.of(
                contextWith(0.0, DEFAULT_SIZE, 20_000L, 420_000_000L, 0L, 0, ES_RELATIVE_MILLI),
                contextWith(1.0, DEFAULT_SIZE, 20_000L, 420_000_000L, 0L, 0, ES_RELATIVE_MILLI),
                contextWith(DEFAULT_MARGIN, 0.0, 20_000L, 420_000_000L, 0L, 0, ES_RELATIVE_MILLI),
                contextWith(DEFAULT_MARGIN, 1.5, 20_000L, 420_000_000L, 0L, 0, ES_RELATIVE_MILLI)
        );

        invalidContextList.forEach(context -> assertThrows(
                IllegalArgumentException.class,
                () -> strategy.evaluate(context).newOrders()
        ));
    }

    private static BotVisibleEvent eventOf(EventType type) {
        return new BotVisibleEvent(0L, type, null, null, null, null);
    }

    /** BotContext에 필드가 추가되면 이 헬퍼만 고치면 된다. */
    private static BotContext contextWith(
            double margin,
            double size,
            long currentPricePt,
            long availableBalanceUnit,
            long availableQuantity,
            int feeRateBp,
            Long esRelativeMilli
    ) {
        return contextWith(
                margin, size, currentPricePt, availableBalanceUnit, availableQuantity, feeRateBp,
                esRelativeMilli, List.of());
    }

    private static BotContext contextWith(
            double margin,
            double size,
            long currentPricePt,
            long availableBalanceUnit,
            long availableQuantity,
            int feeRateBp,
            Long esRelativeMilli,
            List<BotVisibleEvent> events
    ) {
        return new BotContext(
                BOT_MEMBER_ID,
                PLAYER_ID,
                currentPricePt,
                List.of(currentPricePt),
                LISTING_PRICE_PT,
                esRelativeMilli,
                availableBalanceUnit,
                availableQuantity,
                feeRateBp,
                paramsOf(margin, size),
                null,
                null,
                null,
                7_500,
                6_000,
                events
        , null, null);
    }

    private static JsonNode paramsOf(double margin, double size) {
        return new ObjectMapper().createObjectNode()
                .put("margin", margin)
                .put("size", size);
    }
}
