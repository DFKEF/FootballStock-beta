package com.dfkef.footballstock.feed.domain;

/**
 * 경기 수집 시작부터 배당 정산 완료까지의 내부 생명주기 상태.
 * <p>
 * 선수 거래 상태와는 별개다. 특히 {@code SETTLEMENT_HELD}는 배당만 멈추며,
 * 선수 주문·체결 가능 여부를 바꾸지 않는다.
 * <p>
 * <b>전이</b> — 상태를 바꾸는 규칙은 {@link Fixture}의 상태 메서드에 있다.
 * API-Football {@code status.short}를 이 값으로 옮기는 곳은 {@code ApiFootballFixtureProvider.normalizeStatus}다.
 */
public enum FixtureStatus {
    /** 일정과 추적 명단이 등록되어 킥오프 전 폴링을 기다리는 경기. */
    SCHEDULED,

    /** 외부 API가 진행 중으로 확인해 상태·이벤트·스탯을 계속 폴링하는 경기. */
    LIVE,

    /**
     * FT 데이터와 보유량 스냅샷은 확정됐지만 정정 유예와 배당 지급은 남은 경기.
     * 유예가 지나면 정산 스케줄러가 처리한다.
     */
    FINISHED,

    /**
     * 정상 종료가 아니라 자동 정산하지 않는 경기 — 시작 시각 미정·연기·취소·몰수 등
     * (API-Football {@code status.short}의 {@code TBD·PST·CANC·ABD·AWD·WO}).
     * <p>
     * 한 종류로 묶는 이유: 배당 입장에서는 전부 "자동 정산하지 말고 사람이 판단"으로
     * 같다. {@code SUSP·INT}는 이 상태로 닫지 않고 {@code LIVE}로 계속 추적한다.
     * {@code FINISHED}로 접으면 아무도 안 뛴 경기에 전원 0점 배당이 확정된다.
     */
    VOID,

    /**
     * 피드 검토가 끝날 때까지 관리자가 배당 정산만 멈춘 종료 경기.
     * 거래 정지 상태가 아니므로 선수 주문·체결 가능 여부에는 영향을 주지 않는다.
     */
    SETTLEMENT_HELD,

    /**
     * 보류 중이던 경기의 배당을 관리자가 영구히 취소한 종료 경기.
     * 되돌리지 않는 끝 상태라 보류 해제·자동 정산·수집 반영 어느 경로도 이 경기를 다시 열지 않는다.
     */
    SETTLEMENT_CANCELED,

    /** 선수별 배당 지급까지 성공해 자동 정산 생명주기가 끝난 경기. */
    SETTLED
}
