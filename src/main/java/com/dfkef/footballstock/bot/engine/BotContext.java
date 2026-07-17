package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.util.List;

/**
 * 봇 하나가 보는 세계의 스냅샷 — D31의 핵심: visibleEvents는 이미
 * receivedAt ≤ now − reactionLatency 필터를 통과한 것만 담는다 (봇은 필터 존재를 모름).
 * TODO Week 3: 시장 스냅샷(최근 체결가·호가)·보유·잔액 필드 본인 확정.
 */
public record BotContext(
        long botMemberId,
        List<PlayerMatchEvent> visibleEvents
) {
}
