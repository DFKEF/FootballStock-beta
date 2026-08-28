package com.dfkef.footballstock.market.dto;

/** 일일 수익률 리더보드의 회원 한 명을 나타낸다 (D18). */
public record LeaderboardResponse(
        int rank,
        long memberId,
        String nickname,
        String role,
        long totalAssetUnit,
        long dailyReturnBp
) {
}
