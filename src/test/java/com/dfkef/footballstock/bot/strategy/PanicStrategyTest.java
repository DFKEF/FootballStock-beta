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
 * {@link PanicStrategy} 검증 — 나쁜 뉴스에 과잉 반응해 투매, 좋은 소식엔 소량 안도 매수,
 * 회복은 느림 (BOT-DESIGN §2.3).
 * <p>
 * 현재 {@link BotContext}에는 현재가·보유 수량이 없어 투매 주문의 가격·수량을 표현할
 * 수 없다. <b>BotContext에 현재가·보유 수량·E[s] 상태·성향 파라미터 필드 확정 후
 * 추가할 케이스</b> (BOT-DESIGN §1 공식 ④·§2.3, §3 시드 pan_1: dumpRate 5%·dumpPortion 0.5):
 * <ul>
 *   <li>나쁜 이벤트 투매: INJURY 감지 → E[s] ×0.70(공포 열 — 실적봇 0.90보다 가혹) 후
 *       SELL @ 현재가×(1−dumpRate), 수량 = 보유×dumpPortion.
 *       손계산 예 — 현재가 10,000pt·보유 40주면 SELL @ 10,000×0.95 = 9,500pt, 20주
 *   <li>SUSPENSION(×0.85)·퇴장·벤치행도 같은 투매 경로 — 이벤트별 계수만 다름
 *   <li>좋은 이벤트 안도 매수: RETURN 등 → BUY 소량 @ 현재가×1.02
 *   <li>보유 0이면 투매할 것이 없음 → 빈 결과 (잔액 0이면 안도 매수도 생략)
 *   <li>느린 회복: 새 이벤트가 없으면 E[s] ← E[s] + recovery×(1.0−E[s])만 진행하고
 *       주문은 없음 — E[s] 상태를 어디에 보관할지(엔진이 넘겨줄지) 확정 필요
 *   <li>옐로카드(×0.98)는 투매 목록(INJURY·퇴장·SUSPENSION·벤치)에 없음 —
 *       기대치 미세 조정만 할지, 소량 매도할지 구현 시 확정
 * </ul>
 * HIGH/LOW 강도의 수량 축소는 엔진 계층({@code intensityPolicy.scale},
 * PLAYER-EXCHANGE-DESIGN §7.2)이 담당하므로 이 전략 테스트의 범위 밖이다.
 */
@Disabled("5단계: BotContext 이벤트·상태 입력과 패닉 전략 구현 후 활성화")
class PanicStrategyTest {

    private static final long BOT_MEMBER_ID = 44L;

    private final FairValueCalculator fairValueCalculator = mock(FairValueCalculator.class);
    private final PanicStrategy strategy = new PanicStrategy(fairValueCalculator);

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
    @Disabled("BotContext에 이벤트·잔액·보유량을 추가하고 실제 주문 테스트와 함께 활성화")
    @DisplayName("보이는 이벤트가 없으면 관망 — null이 아니라 빈 리스트 (BOT-DESIGN §2.3)")
    void noEventsMeansNoOrders() {
        // §2.3 공포형은 새 나쁜/좋은 이벤트에만 반응한다. 이벤트가 없는 틱은
        // (내부 회복만 진행하고) 주문을 만들지 않는다
        List<OrderIntent> intents = strategy.evaluate(contextWith(List.of()));

        assertNotNull(intents);
        assertTrue(intents.isEmpty());
    }

    @Test
    @Disabled("실제 패닉 매도 또는 안도 매수 결과를 구성할 수 있을 때 활성화")
    @DisplayName("같은 컨텍스트에는 같은 결과 — 재현성 (D31)")
    void sameContextGivesSameResult() {
        // 부상 이벤트가 보이는 컨텍스트라도, 같은 스냅샷이면 같은 의도가 나와야
        // 리플레이 밸런싱(D31)이 성립한다
        BotContext ctx = contextWith(List.of(eventOf(EventType.INJURY)));

        assertEquals(strategy.evaluate(ctx), strategy.evaluate(ctx));
    }
}
