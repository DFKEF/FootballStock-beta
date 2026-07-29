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
 * {@link MarketMakerStrategy} 검증 — 기준가 ±halfSpread 양방향 호가, 재고 치우침 스큐,
 * 자산 한도 안에서만 수량 (BOT-DESIGN §2.4, D44).
 * <p>
 * 이 전략은 BotContext javadoc이 명시한 대로 <b>필드 확정이 선행 조건</b>이다.
 * 현재 컨텍스트에는 기준가·재고·현금이 없어 아래 핵심 케이스를 표현할 수 없다.
 * <b>BotContext에 대상 선수 ID·기준가(최근 체결가, 없으면 상장가)·가용 현금·가용
 * 재고(quantity−lockedQuantity)·MM 파라미터 필드 확정 후 추가할 케이스</b>
 * (BOT-DESIGN §2.4, §3 시드 mm_1: halfSpread 0.6%·quoteSize 30·targetInventory
 * 3,000·maxInventory 3,000·skewFactor 0.02·maxAbsSkew 0.02):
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
 * HIGH/LOW 강도의 수량 축소는 엔진 계층({@code intensityPolicy.scale},
 * PLAYER-EXCHANGE-DESIGN §7.2)이 담당하므로 이 전략 테스트의 범위 밖이다.
 */
@Disabled("5단계: BotContext 가격·잔액·재고 입력과 시장조성 전략 구현 후 활성화")
class MarketMakerStrategyTest {

    private static final long BOT_MEMBER_ID = 45L;

    private final MarketMakerStrategy strategy = new MarketMakerStrategy();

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
    @Disabled("BotContext에 기준가·잔액·재고를 추가하고 실제 호가를 단언할 때 활성화")
    @DisplayName("기준가를 알 수 없으면 호가를 내지 않는다 — null이 아니라 빈 리스트")
    void noReferencePriceMeansNoQuotes() {
        // §2.4 기준가 = 최근 체결가, 없으면 상장가. 현재 컨텍스트에는 둘 다 없으므로
        // 호가를 지어내면 안 된다 (BotStrategy 계약: 없으면 빈 리스트)
        List<OrderIntent> intents = strategy.evaluate(contextWith(List.of()));

        assertNotNull(intents);
        assertTrue(intents.isEmpty());
    }

    @Test
    @Disabled("실제 양방향 호가 테스트와 함께 활성화해야 constant-empty 구현을 막을 수 있음")
    @DisplayName("이벤트는 호가에 영향을 주지 않는다 — MM은 가격 방향 의견이 없다 (BOT-DESIGN §2.4)")
    void ignoresEvents() {
        // §2.4 "보는 것: 현재가와 자기 재고·현금뿐" — 골·부상이 보여도 호가 공식은 그대로
        BotContext withEvents = contextWith(List.of(
                eventOf(EventType.GOAL),
                eventOf(EventType.INJURY)));
        BotContext withoutEvents = contextWith(List.of());

        assertEquals(strategy.evaluate(withoutEvents), strategy.evaluate(withEvents));
    }

    @Test
    @Disabled("실제 호가 결과를 만드는 컨텍스트를 구성할 수 있을 때 활성화")
    @DisplayName("같은 컨텍스트에는 같은 결과 — 재현성 (D31)")
    void sameContextGivesSameResult() {
        BotContext ctx = contextWith(List.of(eventOf(EventType.GOAL)));

        assertEquals(strategy.evaluate(ctx), strategy.evaluate(ctx));
    }
}
