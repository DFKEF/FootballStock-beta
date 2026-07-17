package com.dfkef.footballstock.economy.domain;

/**
 * §4.3/D24 계정 종류. USER·TREASURY 합이 유통량, DIVIDEND_POOL·BONUS_POOL 누적 차변이 발행량,
 * FEE_SINK 누적 대변이 소각량. SHARE_ISSUER는 주식 발행 상대계정 (Σshare_delta=0 유지용).
 */
public enum AccountType {
    USER, TREASURY, FEE_SINK, DIVIDEND_POOL, BONUS_POOL, SHARE_ISSUER
}
