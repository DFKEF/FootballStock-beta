package com.dfkef.footballstock.user.domain;

/**
 * 알림 사건 종류 4가지(D47). 받는 사람은 사건의 직접 당사자·보유자로 한정한다.
 * <ul>
 *   <li>{@link #TRADE_EXECUTED} — 내 주문이 체결됨(매수자·매도자 각각)
 *   <li>{@link #DIVIDEND_PAID} — 경기 배당이 지급됨(회원·경기당 한 건, 금액 합산)
 *   <li>{@link #FIXTURE_FINISHED} — 내가 보유한 선수가 뛴 경기가 끝남
 *   <li>{@link #PLAYER_STATUS_CHANGED} — 내가 보유한 선수의 거래 상태가 바뀜
 * </ul>
 */
public enum NotificationType {
    TRADE_EXECUTED,
    DIVIDEND_PAID,
    FIXTURE_FINISHED,
    PLAYER_STATUS_CHANGED,
    ADMIN_NOTICE
}
