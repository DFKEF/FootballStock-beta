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
 * {@link ValueInvestorStrategy} 검증 — 공정가 대비 싸면 매수, 비싸면 매도, 밴드 안이면 관망 (BOT-DESIGN §2.1).
 * <p>
 * 현재 {@link BotContext}에는 시장 스냅샷 필드가 없어(봇 회원 ID + 보이는 이벤트뿐)
 * 아래 케이스는 지금 표현할 수 없다. <b>BotContext에 현재가·상장가·E[s] 상태·가용
 * 잔액·성향 파라미터 필드 확정 후 추가할 케이스</b> (BOT-DESIGN §2.1·§3):
 * <ul>
 *   <li>저평가 매수: 현재가 &lt; fair×(1−margin) → BUY @ min(fair, 현재가×1.05).
 *       손계산 예 — fair 21,600pt·margin 2%면 21,600×0.98 = 21,168pt 미만에서 매수.
 *       현재가 20,000pt일 때 호가는 min(21,600, 20,000×1.05=21,000) = 21,000pt
 *   <li>고평가 매도: 현재가 &gt; fair×(1+margin) → SELL @ max(fair, 현재가×0.95).
 *       손계산 예 — 21,600×1.02 = 22,032pt 초과에서 매도.
 *       현재가 23,000pt일 때 호가는 max(21,600, 23,000×0.95=21,850) = 21,850pt
 *   <li>무시 밴드: 공정가 ±margin 안이면 관망 — 경계값(정확히 fair×(1±margin))은
 *       부등호가 엄격(&lt;, &gt;)이므로 관망 쪽
 *   <li>수량 = 가용 예산 ÷ 현재가 × sizeFactor; 잔액 0이면 매수 의도 없음 → 빈 결과
 *   <li>성향 3종(보수 margin 3% / 중간 2% / 공격 1%, BOT-DESIGN §3 표) 파라미터라이즈
 * </ul>
 * HIGH/LOW 강도의 수량 축소는 엔진 계층({@code intensityPolicy.scale},
 * PLAYER-EXCHANGE-DESIGN §7.2)이 담당하므로 이 전략 테스트의 범위 밖이다.
 */
@Disabled("5단계: BotContext 공정가·가격 입력과 가치투자 전략 구현 후 활성화")
class ValueInvestorStrategyTest {

    private static final long BOT_MEMBER_ID = 42L;

    private final FairValueCalculator fairValueCalculator = mock(FairValueCalculator.class);
    private final ValueInvestorStrategy strategy = new ValueInvestorStrategy(fairValueCalculator);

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
    @Disabled("BotContext에 공정가·현재가·잔액을 추가하고 실제 주문 테스트와 함께 활성화")
    @DisplayName("주문할 것이 없으면 null이 아니라 빈 리스트 (BotStrategy 계약)")
    void noActionReturnsEmptyListNotNull() {
        // BotStrategy javadoc: "제출할 주문 의도 목록 (없으면 빈 리스트)"
        List<OrderIntent> intents = strategy.evaluate(contextWith(List.of()));

        assertNotNull(intents);
        assertTrue(intents.isEmpty());
    }

    @Test
    @Disabled("실제 저평가 매수·고평가 매도 테스트와 함께 활성화해야 constant-empty 구현을 막을 수 있음")
    @DisplayName("소문·옐로카드만 보이면 관망 — 실적봇의 무시 목록 (BOT-DESIGN §2.1)")
    void ignoresRumorsAndYellowCards() {
        // §2.1 "무시: 가격 추세, 소문, 옐로카드" — §1 공식 ④에서도 실적봇 열은
        // TRANSFER_RUMOR ×1.00, 옐로카드 ×1.00. 이 이벤트만으로는 주문이 나오면 안 된다
        BotContext ctx = contextWith(List.of(
                eventOf(EventType.TRANSFER_RUMOR),
                eventOf(EventType.YELLOW_CARD)));

        assertTrue(strategy.evaluate(ctx).isEmpty());
    }

    @Test
    @Disabled("실제 가치투자 주문을 만드는 컨텍스트를 구성할 수 있을 때 활성화")
    @DisplayName("같은 컨텍스트에는 같은 결과 — 재현성 (D31)")
    void sameContextGivesSameResult() {
        // BotStrategy javadoc: 순수 함수에 가깝게 유지 — 리플레이 테스트의 전제 (D31)
        BotContext ctx = contextWith(List.of(eventOf(EventType.INJURY)));

        assertEquals(strategy.evaluate(ctx), strategy.evaluate(ctx));
    }
}
