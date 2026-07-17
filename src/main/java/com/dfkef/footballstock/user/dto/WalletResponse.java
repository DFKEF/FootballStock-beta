package com.dfkef.footballstock.user.dto;

/** 표시 단위는 pt (내부 unit → 변환은 Money 유틸, D22). */
public record WalletResponse(long balancePt, long lockedBalancePt) {
}
