package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.util.List;

/**
 * 봇 하나가 보는 세계의 스냅샷.
 * <p>
 * TODO Week 3: 시장 스냅샷(최근 체결가·호가)·보유·잔액 필드는 본인이 확정할 것.
 * <b>{@code MarketMakerStrategy}를 쓰기 전에 먼저 확정해야 한다</b> — 그 전략이
 * 요구하는 최소 입력은 다음과 같다 (BOT-DESIGN §2.4):
 * <ul>
 *   <li>대상 선수 ID
 *   <li>기준가 = 최근 체결가, 없으면 상장가
 *   <li>가용 현금 ({@code balance} — 예약분 제외, 새 호가에 쓸 수 있는 돈)
 *   <li>가용 재고 ({@code quantity − lockedQuantity})
 *   <li>{@code bot_config.params} — halfSpread·quoteSize·targetInventory 등
 * </ul>
 * 가용 현금·재고가 필요한 이유는 수량 클램프다 — 자산을 넘는 호가를 내면
 * 체결 시점에 잔액 부족으로 실패하므로, 낼 수 있는 만큼만 낸다 (D44).
 *
 * @param botMemberId    이 컨텍스트를 받는 봇의 회원 ID
 * @param visibleEvents  이 봇에게 보이는 이벤트. D31의 핵심 — 이미
 *                       {@code receivedAt <= now - reactionLatency} 필터를 통과한
 *                       것만 담겨 있고, 봇 구현체는 이 필터의 존재 자체를 모른다
 */
public record BotContext(
        long botMemberId,
        List<PlayerMatchEvent> visibleEvents
) {
}
