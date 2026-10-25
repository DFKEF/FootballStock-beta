package com.dfkef.footballstock.player.provider.dto;

/**
 * 대회 하나의 시즌 집계 — provider 응답 한 항목에 대응한다.
 * <p>
 * Provider는 외부 응답의 팀·대회 식별자와 원시 집계만 반환한다.
 * 대회 유형은 이 레코드에서 정하지 않고 상장 경로가
 * {@code competition_classification}에서 {@code leagueId}로 조회한다.
 * <p>
 * <b>평균 평점의 결측은 provider가 판정하지 않는다.</b> {@code null}을 그대로 담아
 * 반환하고, 실패 여부는 상장 경로가 아래 순서로 정한다.
 * <ol>
 *   <li>{@code team.national}이 참이면 국가대표 조각이므로 제외
 *   <li>미분류 대회는 경고 후 제외하고, {@code competition_classification}이 {@code EXCLUDED_FROM_ES0}면 제외
 *   <li>포함 대회에서 출전 0회는 문맥만 보존하고, 출전 양수·시간 결측은 점수에서 자동 제외
 *   <li>출전·시간이 있고 평점이 {@code null}이면 관리자 중립 평점 또는 제외 선택을 검토
 * </ol>
 * 이 순서가 뒤집히면 제외될 조각의 결측이 상장을 막는다 — 케인 2023/24 토트넘
 * 프리시즌 조각이 {@code appearances=3, rating=null}이라 실제로 그렇게 된다.
 * 그래서 {@code avgRatingMilli}와 {@code minutes}는 원본 결측을 표현하는 {@code Integer}다.
 * <p>
 * <b>만드는 곳</b> — {@code ApiFootballPlayerStatsProvider.fetchSeasonStats}, {@code ManualPlayerDataProvider}(수동 상장).
 * <br><b>쓰는 곳</b> — {@code ListingService}(조각 필터·분모 팀 판정), {@code StatScoreCalculator.seasonAggregateMilli}(시즌 ΣS 근사).
 *
 * @param teamId         API-Football {@code team.id} — {@code team.national} 조회와
 *                       소속 구간 판정의 키
 * @param leagueId       API-Football {@code statistics[].league.id}
 * @param appearances    출전 경기 수
 * @param lineups        선발 수 (교체출전 = {@code appearances − lineups})
 * @param goals          골 합
 * @param assists        도움 합
 * @param avgRatingMilli 평균 평점 × 1,000. <b>결측이면 {@code null}을 그대로 담는다</b> —
 *                       0으로 바꾸면 "평점 0점"이 되어 양방향 평점 항이 크게 음수가 된다
 * @param redCards       레드카드 합 ({@code cards.red + cards.yellowred})
 * @param minutes        출전 시간 합(분). 명시적 0분은 0, 시간 결측은 {@code null}로 표현한다
 */
public record SeasonCompetitionStats(
        long teamId,
        long leagueId,
        int appearances,
        int lineups,
        long goals,
        long assists,
        Integer avgRatingMilli,
        int redCards,
        Integer minutes
) {
}
