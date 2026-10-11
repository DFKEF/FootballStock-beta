package com.dfkef.footballstock.market.dto;

/**
 * 일일 수익률·배당 리더보드의 회원 한 명을 나타낸다 (D18).
 * <p>
 * <b>만드는 곳</b> — {@code LeaderboardService}. <b>쓰는 곳</b> — {@code LeaderboardController}({@code /api/leaderboard/returns}·{@code /dividends}·{@code /me}).
 * {@code dailyReturnBp}는 마지막 평가 시점까지 오늘 들어온 {@code SEED}·{@code DAILY_BONUS} 입금을 뺀 총자산으로 계산한다.
 *
 * @param rank 요청한 정렬 기준의 순위
 * @param memberId 회원 ID
 * @param nickname 표시 닉네임
 * @param role 회원 역할
 * @param totalAssetUnit 마지막 평가 시점의 총자산(unit)
 * @param dailyReturnBp 전날 UTC 마감 대비 일일 수익률(BP)
 * @param dailyDividendUnit 오늘 UTC 0시부터 마지막 평가 시점까지 지급받은 배당 합계(unit)
 */
public record LeaderboardResponse(
        int rank,
        long memberId,
        String nickname,
        String role,
        long totalAssetUnit,
        long dailyReturnBp,
        long dailyDividendUnit
) {
}
