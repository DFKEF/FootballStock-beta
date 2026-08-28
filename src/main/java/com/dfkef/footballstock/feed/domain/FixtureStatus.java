package com.dfkef.footballstock.feed.domain;

public enum FixtureStatus {
    SCHEDULED, LIVE, FINISHED,

    /**
     * 정상 종료가 아니라 끝난 경기 — 연기·중단·취소·몰수 등
     * (API-Football {@code status.short}의 {@code PST·CANC·ABD·SUSP·INT·AWD·WO}).
     * <p>
     * 한 종류로 묶는 이유: 배당 입장에서는 전부 "자동 정산하지 말고 사람이 판단"으로
     * 같다. {@code FINISHED}로 접으면 아무도 안 뛴 경기에 전원 0점 배당이 확정된다.
     */
    VOID,

    /** 피드 검토가 끝날 때까지 관리자가 배당 정산만 멈춘 종료 경기. */
    SETTLEMENT_HELD,

    SETTLED
}
