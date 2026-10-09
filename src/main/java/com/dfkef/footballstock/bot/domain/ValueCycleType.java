package com.dfkef.footballstock.bot.domain;

/**
 * Value 매매 회차의 종류 (BOT-DESIGN §7.3).
 * <ul>
 *   <li>{@code BUY} — 최우선 매도호가 ≤ 0.90F에서 시작. 시작 가용 현금의 10%(LOW는 설정 비율을 곱한 값)가 예산</li>
 *   <li>{@code PARTIAL_SELL} — 최우선 매수호가 ≥ 1.25F에서 시작. 시작 총보유량의 25%(최소 1주)가 목표</li>
 *   <li>{@code FULL_SELL} — 최우선 매수호가 ≥ 1.50F에서 우선 시작. 남은 보유량 전부가 목표</li>
 * </ul>
 * 봇·종목마다 BUY 회차 하나와 매도 회차(부분·전량 중 하나) 하나가 동시에 열릴 수 있다.
 * <b>정하는 곳</b> — {@code ValueInvestorStrategy.sellSignal}·{@code buySignal}.
 */
public enum ValueCycleType {
    BUY, PARTIAL_SELL, FULL_SELL
}
