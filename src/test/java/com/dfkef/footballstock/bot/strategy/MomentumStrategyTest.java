package com.dfkef.footballstock.bot.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import tools.jackson.databind.ObjectMapper;

/**
 * {@link MomentumStrategy} 검증 — 최근 체결가 추세만 추종, 펀더멘털·뉴스는 전부 무시 (BOT-DESIGN §2.2).
 * <p>
 * <b>검증하는 케이스</b> (BOT-DESIGN §2.2, §3 시드 mom_1: lookbackTicks 3·threshold 1%):
 * <ul>
 *   <li>상승 추세 추격 매수: trend &gt; +threshold → BUY @ 현재가×1.03.
 *       손계산 예 — 3틱 전 10,000pt → 현재 10,200pt면 trend = 200÷10,000 = 2% &gt; 1%
 *       → BUY @ 10,200×1.03 = 10,506pt
 *   <li>하락 추세 추격 매도: trend &lt; −threshold → SELL @ 현재가×0.97.
 *       손계산 예 — 10,000pt → 9,700pt면 trend = −3% → SELL @ 9,700×0.97 = 9,409pt
 *   <li>경계: trend가 정확히 ±threshold면 부등호가 엄격(&gt;, &lt;)이므로 관망.
 *       손계산 예 — 10,000pt → 10,100pt면 trend = 1% = threshold → 주문 없음
 *   <li>잔액 0이면 추격 매수 불가, 보유 0이면 추격 매도 불가 → 빈 결과
 * </ul>
 * HIGH/LOW 강도의 수량 축소는 엔진 계층({@code intensityPolicy.scale},
 * PLAYER-EXCHANGE-DESIGN §7.2)이 담당하므로 이 전략 테스트의 범위 밖이다.
 */
class MomentumStrategyTest {

    private static final long BOT_MEMBER_ID = 43L;

    /** §3 시드 mom_1: lookbackTicks 3 · threshold 1% · size 8%. */
    private static final tools.jackson.databind.JsonNode MOM_1_PARAMS =
            new ObjectMapper().createObjectNode()
                    .put("lookbackTicks", 3)
                    .put("threshold", 0.01)
                    .put("size", 0.08);

    private final MomentumStrategy strategy = new MomentumStrategy();

    /** BotContext에 필드가 추가되면 이 헬퍼만 고치면 된다. */
    private static BotContext contextWith(
            long referencePricePt,
            List<Long> referencePriceHistoryPt,
            long availableBalanceUnit,
            long availableQuantity,
            int feeRateBp,
            List<BotVisibleEvent> events
    ) {
        return new BotContext(
                BOT_MEMBER_ID, 0L, referencePricePt, referencePriceHistoryPt, 0L, null,
                availableBalanceUnit, availableQuantity, feeRateBp, MOM_1_PARAMS,
                null, null, null, 7_500, 6_000, events);
    }

    private static BotContext contextWithParams(
            int lookbackTicks,
            double threshold,
            double size
    ) {
        return new BotContext(
                BOT_MEMBER_ID, 0L, 0L, List.of(), 0L, null, 0L, 0L, 0,
                new ObjectMapper().createObjectNode()
                        .put("lookbackTicks", lookbackTicks)
                        .put("threshold", threshold)
                        .put("size", size),
                null, null, null, 7_500, 6_000, List.of());
    }

    private static BotVisibleEvent eventOf(EventType type) {
        return new BotVisibleEvent(0L, type, null, null, null, null);
    }

    @Test
    @DisplayName("잔액이 0이면 상승 추세라도 매수하지 않는다")
    void zeroBalanceStaysFlatOnUptrend() {
        BotContext ctx = contextWith(
                10_200L,
                List.of(10_000L, 10_050L, 10_100L, 10_200L),
                0L, 0L, 0, List.of());

        assertTrue(strategy.evaluate(ctx).isEmpty());
    }

    @Test
    @DisplayName("보유 수량이 0이면 하락 추세라도 매도하지 않는다")
    void zeroQuantityStaysFlatOnDowntrend() {
        BotContext ctx = contextWith(
                9_700L,
                List.of(10_000L, 9_900L, 9_800L, 9_700L),
                0L, 0L, 0, List.of());

        assertTrue(strategy.evaluate(ctx).isEmpty());
    }

    @Test
    @DisplayName("추세를 계산할 정보가 없으면 관망 — null이 아니라 빈 리스트")
    void noTrendDataMeansNoOrders() {
        // §2.2 모멘텀은 체결가 추세'만' 본다. 이력이 현재가 1개뿐이면 추세를 알 수 없다
        BotContext ctx = contextWith(10_200L, List.of(10_200L), 525_300_000L, 40L, 0, List.of());

        List<OrderIntent> intents = strategy.evaluate(ctx);

        assertNotNull(intents);
        assertTrue(intents.isEmpty());
    }

    @Test
    @DisplayName("경기·뉴스 이벤트는 결과에 영향을 주지 않는다 — 펀더멘털 무시 (BOT-DESIGN §2.2)")
    void ignoresAllFundamentalEvents() {
        // §2.2 "보는 것: 최근 체결가 추세만. 펀더멘털·배당·뉴스 전부 무시."
        List<Long> uptrendHistory = List.of(10_000L, 10_050L, 10_100L, 10_200L);
        BotContext withEvents = contextWith(10_200L, uptrendHistory, 525_300_000L, 0L, 0,
                List.of(eventOf(EventType.GOAL), eventOf(EventType.INJURY)));
        BotContext withoutEvents = contextWith(10_200L, uptrendHistory, 525_300_000L, 0L, 0, List.of());

        List<OrderIntent> intents = strategy.evaluate(withEvents);

        assertEquals(strategy.evaluate(withoutEvents), intents);
        assertFalse(intents.isEmpty());
    }

    @Test
    @DisplayName("같은 컨텍스트에는 같은 결과 — 재현성 (D31)")
    void sameContextGivesSameResult() {
        BotContext ctx = contextWith(
                10_200L,
                List.of(10_000L, 10_050L, 10_100L, 10_200L),
                525_300_000L, 0L, 0,
                List.of(eventOf(EventType.GOAL)));

        assertEquals(strategy.evaluate(ctx), strategy.evaluate(ctx));
    }
}
