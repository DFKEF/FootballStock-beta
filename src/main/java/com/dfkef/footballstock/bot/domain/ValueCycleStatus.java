package com.dfkef.footballstock.bot.domain;

/**
 * Value 매매 회차의 상태.
 * <ul>
 *   <li>{@code OPEN} — 진행 중. 남은 예산·목표 안에서 주문한다</li>
 *   <li>{@code SUSPENDED} — Value 거래가 일시 중단됨. 미체결 주문은 취소했고 사용량·예산·목표는 보존한다</li>
 *   <li>{@code CLOSED} — 종료. 다시 열지 않는다</li>
 * </ul>
 * <b>바꾸는 곳</b> — {@code ValueTradingCycle.suspend}·{@code resume}·{@code close}.
 * OPEN·SUSPENDED를 "살아 있는 회차"로 보고 함께 조회한다({@code ValueTradingCycleService}).
 */
public enum ValueCycleStatus {
    OPEN, SUSPENDED, CLOSED
}
