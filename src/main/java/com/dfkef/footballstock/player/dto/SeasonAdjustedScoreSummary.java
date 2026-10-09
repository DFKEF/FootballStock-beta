package com.dfkef.footballstock.player.dto;

import java.util.Set;

/**
 * 상장 기준값 계산과 근거 저장에 사용하는 한 시즌의 계산 결과.
 * <p>
 * <b>만드는 곳</b> — {@code ListingService.calculateSeasonAdjustedScores}·{@code ListingService.previewListing}
 * (최신 시즌이 앞에 오는 목록).
 * <br><b>쓰는 곳</b> — {@code ListingService.listPlayer}가 두 시즌 값을 {@code Es0Calculator}에 넘기고,
 * 같은 값을 영수증 {@code Es0SeasonInputSnapshot}으로 저장한다(계산용 값과 저장용 엔티티를 이름으로 구분).
 * 미리보기는 같은 단위의 계산 근거와 포함 대회 ID를 응답하며 저장하지 않는다.
 *
 * @param seasonYear 시즌 연도
 * @param adjustedScoreSumMilli 보정 점수 합계 × 1,000
 * @param teamGames 소속 구간의 포함 대회 팀 경기 수
 * @param appearances 같은 포함 대회 범위의 선수 출전 수 — 상장 당시 p₀ 입력
 * @param competitionIds 이 시즌 계산에 실제 포함한 대회 ID
 */
public record SeasonAdjustedScoreSummary(
        int seasonYear,
        long adjustedScoreSumMilli,
        int teamGames,
        int appearances,
        Set<Long> competitionIds
) {
    /** 포함 대회 목록을 따로 모으지 않는 경로용 생성자. 대회 목록은 빈 Set이라 {@code es0_season_competition}에 남는 행이 없다. */
    public SeasonAdjustedScoreSummary(int seasonYear, long adjustedScoreSumMilli,
                                      int teamGames, int appearances) {
        this(seasonYear, adjustedScoreSumMilli, teamGames, appearances, Set.of());
    }
}
