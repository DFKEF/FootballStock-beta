package com.dfkef.footballstock.bot.strategy;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.engine.BotContext;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link MomentumStrategy} 검증 — 최근 체결가 추세만 추종, 펀더멘털·뉴스는 전부 무시 (BOT-DESIGN §2.2).
 * <p>
 * 현재 {@link BotContext}에는 체결가 이력이 없어 추세 3분기를 표현할 수 없다.
 * <b>BotContext에 현재가·체결가 이력(lookback틱 전 가격)·성향 파라미터 필드 확정 후
 * 추가할 케이스</b> (BOT-DESIGN §2.2, §3 시드 mom_1: lookbackTicks 3·threshold 1%):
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
@Disabled("5단계: BotContext 추세 입력과 모멘텀 전략 구현 후 활성화")
class MomentumStrategyTest {

    private static final long BOT_MEMBER_ID = 43L;

    private final MomentumStrategy strategy = new MomentumStrategy();

    /** BotContext에 필드가 추가되면 이 헬퍼만 고치면 된다. */
    private static BotContext contextWith(List<PlayerMatchEvent> events) {
        return new BotContext(BOT_MEMBER_ID, events);
    }

    private static PlayerMatchEvent eventOf(EventType type) {
        PlayerMatchEvent event = mock(PlayerMatchEvent.class);
        when(event.getEventType()).thenReturn(type);
        return event;
    }

    @Test
    @Disabled("BotContext에 가격 이력을 추가하고 상승·하락 주문 테스트와 함께 활성화")
    @DisplayName("추세를 계산할 정보가 없으면 관망 — null이 아니라 빈 리스트")
    void noTrendDataMeansNoOrders() {
        // §2.2 모멘텀은 체결가 추세'만' 본다. 추세를 알 수 없는 컨텍스트에서
        // 주문을 지어내면 안 된다 (BotStrategy 계약: 없으면 빈 리스트)
        List<OrderIntent> intents = strategy.evaluate(contextWith(List.of()));

        assertNotNull(intents);
        assertTrue(intents.isEmpty());
    }

    @Test
    @Disabled("실제 추세 주문 테스트와 함께 활성화해야 constant-empty 구현을 막을 수 있음")
    @DisplayName("경기·뉴스 이벤트는 결과에 영향을 주지 않는다 — 펀더멘털 무시 (BOT-DESIGN §2.2)")
    void ignoresAllFundamentalEvents() {
        // §2.2 "보는 것: 최근 체결가 추세만. 펀더멘털·배당·뉴스 전부 무시."
        // 골·부상 이벤트가 보여도, 이벤트 없는 같은 컨텍스트와 결과가 같아야 한다
        BotContext withEvents = contextWith(List.of(
                eventOf(EventType.GOAL),
                eventOf(EventType.INJURY)));
        BotContext withoutEvents = contextWith(List.of());

        assertEquals(strategy.evaluate(withoutEvents), strategy.evaluate(withEvents));
        assertTrue(strategy.evaluate(withEvents).isEmpty());
    }

    @Test
    @Disabled("실제 추세 주문을 만드는 컨텍스트를 구성할 수 있을 때 활성화")
    @DisplayName("같은 컨텍스트에는 같은 결과 — 재현성 (D31)")
    void sameContextGivesSameResult() {
        BotContext ctx = contextWith(List.of(eventOf(EventType.GOAL)));

        assertEquals(strategy.evaluate(ctx), strategy.evaluate(ctx));
    }
}
