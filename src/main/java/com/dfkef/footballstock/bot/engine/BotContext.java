package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.util.List;

/**
 * 봇 하나가 보는 세계의 스냅샷.
 * <p>
 * TODO Week 3: 시장 스냅샷(최근 체결가·호가)·보유·잔액 필드는 본인이 확정할 것.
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
