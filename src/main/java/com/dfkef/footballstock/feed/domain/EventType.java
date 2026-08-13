package com.dfkef.footballstock.feed.domain;

/**
 * 경기 이벤트 + 비경기(뉴스) 이벤트 5종 (D17).
 * 배당은 경기 스탯만(펀더멘털 채널), 뉴스는 봇 기대치 E[s]만(심리 채널) — 배당 계산에서 뉴스 제외.
 */
public enum EventType {
    GOAL, ASSIST, YELLOW_CARD, RED_CARD, SUB_IN, SUB_OUT, VAR, VAR_CANCEL,
    TRANSFER_RUMOR, TRANSFER_CONFIRMED, INJURY, SUSPENSION, RETURN
}
