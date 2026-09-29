package com.dfkef.footballstock.player.domain;

/**
 * 선수 종목의 거래 가능 상태. 거래 중단은 행 삭제가 아니라 상태로 표현한다 — 지우면 과거 체결·보유·거래 기록이 고아가 된다.
 * <p>
 * {@code OrderService}가 선수 락 아래에서 {@code LISTED}가 아니면 새 주문을 거절한다. 취소는 막지 않는다.
 * 경기 배당 보류는 이것과 섞지 않고 {@code FixtureStatus.SETTLEMENT_HELD}로 따로 둔다(D49).
 */
public enum PlayerStatus {
    /** 상장되어 거래할 수 있는 상태. 상장 때 이 값으로 시작한다. */
    LISTED,
    /** 관리 사유(지원 안 되는 리그 이적·장기 결장·데이터 이상 등)로 새 주문을 막은 상태. 기존 주문 취소는 허용한다. */
    SUSPENDED
}
