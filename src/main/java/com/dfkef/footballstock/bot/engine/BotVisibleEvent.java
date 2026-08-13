package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.feed.domain.EventType;

/** 전략이 보는 활성 이벤트의 평탄화된 스냅샷. */
public record BotVisibleEvent(
        long eventId,
        EventType eventType,
        Long externalPlayerId,
        Long externalTeamId,
        EventType supersededEventType,
        Long supersededExternalPlayerId
) {
}
