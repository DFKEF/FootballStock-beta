package com.dfkef.footballstock.feed.provider.dto;

import com.dfkef.footballstock.feed.domain.EventType;

/**
 * provider → EventIngestService로 넘어가는 표준 이벤트 (§8.1 — 모든 provider가 이걸로 정규화).
 * <p>
 * {@code externalEventId}는 provider가 정해 넣는 값이다 — {@code (provider, externalEventId)}
 * 안에서 유일하고, 같은 원본을 다시 읽으면 같은 값이 나와야 한다 (재수신 멱등의 전제).
 * Manual은 사람이 붙이고, API·Replay는 응답 필드를 조합해 만든다. 조합해 만드는 쪽은
 * 아래 둘을 지켜야 한다.
 * <ol>
 *   <li><b>정규화된 이벤트 종류를 넣을 것.</b> 원본 1건이 우리 2건으로 갈라지기 때문이다 —
 *       도움이 있는 골은 GOAL + ASSIST, 교체는 SUB_OUT + SUB_IN. (도움 없는 골과 페널티는
 *       GOAL 1건뿐이다 — 갈라짐은 조건부다.) 종류가 없으면 갈라진 둘이 같은 키가 되어
 *       {@code UNIQUE(provider, external_event_id)}에 걸리고 뒤엣것이 조용히 사라진다
 *   <li><b>갈라진 행도 원본 주인공의 번호를 쓸 것.</b> ASSIST 행의 선수는 도움을 준 선수지만
 *       키에 넣는 번호는 <b>득점자</b>다 (SUB_IN도 나간 선수 기준). 종류만 바꿔 짝을 찾기 위해서다
 * </ol>
 * 시간을 키에 쓴다면 추가시간까지 구분할 것 — 45분과 45+2분은 다른 사건이다. 그래도 겹치면
 * (같은 선수·같은 분·같은 종류) 순번을 붙인다.
 * <p>
 * <b>쓰면 안 되는 재료:</b> 응답 배열의 index(항목이 하나 끼어들면 뒤가 전부 밀려 같은 사건이
 * 새 키를 받는다), 선수 이름(통합 응답의 {@code events}는 축약형, {@code players}는
 * 풀네임이라 소스마다 다르다).
 * <p>
 * <b>만드는 곳</b> — {@code ApiFootballEventProvider}(API 응답 변환), {@code ReplayProvider.start}(JSON {@code events} 블록),
 * {@code ManualProvider}(관리자 입력 본문 — provider와 경기 번호는 덮어쓴다).
 * <b>쓰는 곳</b> — {@code EventIngestService.ingest}가 {@code PlayerMatchEvent} 행으로 저장한다.
 *
 * @param provider 이벤트 공급자 키
 * @param externalEventId provider 안에서 재수신해도 변하지 않는 이벤트 키
 * @param fixtureId 내부 경기 ID. 경기와 무관한 뉴스면 {@code null}
 * @param externalPlayerId 원본 선수 번호. 선수가 없는 사건이면 {@code null}
 * @param externalTeamId 원본 팀 번호. 팀이 없는 뉴스면 {@code null}
 * @param playerName 수신 당시 선수 이름 스냅샷
 * @param eventType 내부 표준 이벤트 종류
 * @param minute 경기 분. 경기와 무관한 뉴스면 {@code null}
 * @param supersedesExternalEventId 이 이벤트가 대체하는 외부 이벤트 키. 정정이 아니면 {@code null}
 */
public record NormalizedEvent(
        String provider,
        String externalEventId,
        Long fixtureId,
        Long externalPlayerId,
        Long externalTeamId,
        String playerName,
        EventType eventType,
        Integer minute,
        String supersedesExternalEventId
) {
    /** 수기 경기 입력의 공급자·경기 번호를 강제하고 나머지 사건 정보는 유지한다. */
    public NormalizedEvent forFixture(String provider, long fixtureId) {
        return new NormalizedEvent(provider, externalEventId, fixtureId, externalPlayerId,
                externalTeamId, playerName, eventType, minute, supersedesExternalEventId);
    }

    /** 수기 뉴스의 공급자·선수 번호를 강제하고 경기·팀·경과 분은 비운다. */
    public NormalizedEvent forPlayerNews(String provider, long externalPlayerId) {
        return new NormalizedEvent(provider, externalEventId, null, externalPlayerId,
                null, playerName, eventType, null, supersedesExternalEventId);
    }

    /** 카드 정정 대상만 연결한다. 현재 사건의 선수·종류·시각은 유지한다. */
    public NormalizedEvent withSupersedesExternalEventId(String supersedesExternalEventId) {
        return new NormalizedEvent(provider, externalEventId, fixtureId, externalPlayerId,
                externalTeamId, playerName, eventType, minute, supersedesExternalEventId);
    }

    /**
     * VAR 사건의 종류·경기·분을 유지하고 취소 대상의 선수 정보·원본 키를 연결한다.
     * @param externalEventId 취소 사건 키. 도움 취소는 원래 VAR 키에 ASSIST를 붙인다
     * @param previousEvent 취소 대상 원본 사건
     */
    public NormalizedEvent forCancellation(String externalEventId, NormalizedEvent previousEvent) {
        return new NormalizedEvent(provider, externalEventId, fixtureId,
                previousEvent.externalPlayerId, previousEvent.externalTeamId, previousEvent.playerName,
                eventType, minute, previousEvent.externalEventId);
    }
}
