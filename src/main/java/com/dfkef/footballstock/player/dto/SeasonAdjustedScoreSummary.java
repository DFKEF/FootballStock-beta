package com.dfkef.footballstock.player.dto;


/**
 * 상장 기준값 계산과 근거 저장에 사용하는 한 시즌의 계산 결과.
 *
 * @param seasonYear 시즌 연도
 * @param adjustedScoreSumMilli 보정 점수 합계 × 1,000
 * @param teamGames 소속 구간의 포함 대회 팀 경기 수
 */
public record SeasonAdjustedScoreSummary(
        int seasonYear,
        long adjustedScoreSumMilli,
        int teamGames
) {
}
