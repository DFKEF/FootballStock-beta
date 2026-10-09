package com.dfkef.footballstock.economy.dto;

/**
 * 거래 기록 재생 검사에서 발견한 불일치의 안정적인 분류.
 * <p>불일치 문구는 바뀔 수 있어서, 화면·집계는 이 분류별 건수({@code IntegrityReport.mismatchCounts})를 쓴다.
 * 세는 곳: {@code TransactionReplayVerifier.verify}.
 */
public enum IntegrityMismatchType {
    /** 주식 변동이 있는데 선수가 비어 있는 행. */
    SHARE_WITHOUT_PLAYER,
    /** 회원 계좌 행인데 회원이 비어 있는 행. */
    USER_WITHOUT_MEMBER,
    /** 한 묶음의 현금 변동 합이 0이 아니다. */
    GROUP_CASH_SUM,
    /** 한 묶음의 주식 변동 합이 0이 아니다. */
    GROUP_SHARE_SUM,
    /** 한 선수의 전체 주식 변동 합이 0이 아니다. */
    PLAYER_SHARE_SUM,
    /** 다시 계산한 회원 현금이 음수다. */
    NEGATIVE_WALLET,
    /** 다시 계산한 회원 보유량이 음수다. */
    NEGATIVE_HOLDING,
    /** 다시 계산한 현금과 실제 지갑이 다르다. */
    WALLET_STATE,
    /** 다시 계산한 보유량과 실제 보유가 다르다. */
    HOLDING_STATE
}
