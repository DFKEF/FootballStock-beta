package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.domain.EventType;

/** provider → EventIngestService로 넘어가는 표준 이벤트 (§8.1 — 모든 provider가 이걸로 정규화). */
public record NormalizedEvent(
        String provider,
        String externalEventId,
        Long fixtureId,
        long playerId,
        EventType eventType,
        Integer minute,
        String supersedesExternalEventId,
        String rawPayload
) {
}
