package com.dfkef.footballstock.bot.dto;

import com.dfkef.footballstock.feed.domain.EventType;

/**
 * 전략이 JPA 연관관계 없이 읽는 활성 이벤트 스냅샷.
 * <p>
 * <b>만드는 곳</b> — {@code BotContextFactory.create}(반응 지연·지터를 통과해 이번 틱에 처음 보이는 이벤트만).
 * <b>쓰는 곳</b> — {@code PanicStrategy}(악재·호재 판정).
 *
 * @param eventId 내부 이벤트 ID
 * @param eventType 현재 유효한 이벤트 종류
 * @param externalPlayerId 원본 이벤트의 외부 선수 번호
 * @param externalTeamId 원본 이벤트의 외부 팀 번호
 * @param supersededEventType 정정 이벤트가 무효화한 원본 종류. 없으면 {@code null}
 * @param supersededExternalPlayerId 정정 이벤트가 무효화한 원본 선수 번호. 없으면 {@code null}
 */
public record BotVisibleEvent(
        long eventId,
        EventType eventType,
        Long externalPlayerId,
        Long externalTeamId,
        EventType supersededEventType,
        Long supersededExternalPlayerId
) {
}
