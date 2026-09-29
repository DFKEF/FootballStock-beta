package com.dfkef.footballstock.feed.domain;

/**
 * 경기 이벤트 + 비경기(뉴스) 이벤트 5종 (D17).
 * 배당은 경기 스탯만(펀더멘털 채널), 뉴스는 봇 기대치 E[s]만(심리 채널) — 배당 계산에서 뉴스 제외.
 * <p>
 * <b>쓰는 곳</b> — provider가 만드는 {@code NormalizedEvent}에 담겨 {@code PlayerMatchEvent.eventType}으로 저장된다.
 * 봇은 {@code BotContextFactory}가 노출 이벤트로 옮긴 뒤 {@code PanicStrategy} 등이 종류별로 반응하고,
 * {@code INJURY}·{@code SUSPENSION}·{@code RETURN}은 봇 기대치 E[s] 보정에도 쓰인다.
 */
public enum EventType {
    /** 선수가 득점한 경기 이벤트. */
    GOAL,

    /** 선수가 득점을 도운 경기 이벤트. */
    ASSIST,

    /** 선수가 경고를 받은 경기 이벤트. */
    YELLOW_CARD,

    /** 선수가 퇴장당한 경기 이벤트. */
    RED_CARD,

    /** 선수가 교체로 들어온 경기 이벤트. */
    SUB_IN,

    /** 선수가 교체로 나간 경기 이벤트. */
    SUB_OUT,

    /** VAR 판독 사실을 알리는 경기 이벤트. */
    VAR,

    /** 앞서 저장한 경기 이벤트를 VAR 판독으로 무효화하는 정정 이벤트. */
    VAR_CANCEL,

    /** 확정되지 않은 이적 소식. */
    TRANSFER_RUMOR,

    /** 확정된 이적 소식. */
    TRANSFER_CONFIRMED,

    /** 선수의 부상 소식. */
    INJURY,

    /** 출전 정지 소식. */
    SUSPENSION,

    /** 부상·출전 정지 뒤 복귀 소식. */
    RETURN
}
