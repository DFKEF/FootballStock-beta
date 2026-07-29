package com.dfkef.footballstock.player.provider;

import java.util.List;

/**
 * 선수의 과거 시즌 집계 스탯 소스 추상화 (§3.3 백필 산정 규정) — 상장 전용.
 * <p>
 * 어떤 외부 서비스를 쓰는지를 상장 도메인이 몰라야 교체할 수 있어 인터페이스로 둔다.
 * 지금 후보는 API-Football
 * {@code /players?id&season}이지만, 무료 티어가 막히거나 품질이 나빠지면 구현체만
 * 갈아끼운다.
 * <p>
 * <b>경기별이 아니라 시즌 집계를 가져온다.</b> 경기별 백필은 팀-시즌당 ~50콜이라
 * MVP 로스터에 ~1,000콜(무료 쿼터로 열흘)이 들고, 집계는 선수·시즌당 1콜로 끝난다.
 * {@code c}가 경기별이 아니라 <b>대회별</b>로만 달라지기 때문에(D41) 가능한 절충이며,
 * 그 대가인 근사 오차(수 %)는 §3.3 규정 표에 명시돼 있다.
 * <p>
 * 반환값은 별도 계산용 레코드로 복사하지 않고
 * {@code StatScoreCalculator.seasonAggregateMilli}에 그대로 들어간다.
 * Provider는 선수 스탯만 책임지며, 대회 분류와 리그 강도 적용은 상장 경로의 책임이다.
 */
public interface PlayerSeasonStatsProvider {

    /**
     * provider를 식별하는 안정적인 키를 반환한다.
     *
     * @return 예: {@code "API_FOOTBALL"} — 상장 감사 로그에 어떤 소스로 산정했는지 남긴다
     */
    String providerKey();

    /**
     * 한 선수의 스탯이 존재하는 시즌 목록을 가져온다.
     * <p>
     * 상장 경로는 여기서 받은 목록을 컷오프 이하로 걸러 최근 2개를 고른다. 목록 자체로
     * "최근 시즌이 끝났는지"는 알 수 없다 — 진행 중인 시즌도 한 경기만 뛰면 들어오고,
     * 그 판정이 선수마다 갈린다. 살리바는 월드컵 때문에 2026이 이미 있고 흐비차는 2025까지다.
     * 그래서 "가장 최근 하나를 빼는" 방식을 쓰지 않는다.
     *
     * @param externalPlayerId provider 기준 선수 식별자
     * @return 시즌 시작 연도 목록. 정렬 순서를 신뢰하지 않는다
     */
    List<Integer> fetchSeasons(long externalPlayerId);

    /**
     * 한 선수의 한 시즌 스탯을 <b>대회별로 쪼개</b> 가져온다.
     *
     * @param externalPlayerId provider 기준 선수 식별자 (API-Football이면 {@code player.id})
     * @param season           시즌 시작 연도 (예: {@code 2024} = 2024/25)
     * @return 그 시즌에 뛴 대회별 집계 목록. 한 시즌에 이적했다면 팀별로도 나뉜다
     */
    List<SeasonCompetitionStats> fetchSeasonStats(long externalPlayerId, int season);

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
     *   <li>{@code competition_classification}이 {@code EXCLUDED_FROM_ES0}면 제외
     *   <li>남은 <b>포함 대회</b>에서 출전 수가 1 이상인데 평점이 {@code null}이면 상장 실패
     * </ol>
     * 이 순서가 뒤집히면 제외될 조각의 결측이 상장을 막는다 — 케인 2023/24 토트넘
     * 프리시즌 조각이 {@code appearances=3, rating=null}이라 실제로 그렇게 된다.
     * 그래서 {@code avgRatingMilli}가 {@code Integer}다.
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
     * @param minutes        출전 시간 합(분) — 응답 검증용
     */
    record SeasonCompetitionStats(
            long teamId,
            long leagueId,
            int appearances,
            int lineups,
            long goals,
            long assists,
            Integer avgRatingMilli,
            int redCards,
            int minutes
    ) {
    }
}
