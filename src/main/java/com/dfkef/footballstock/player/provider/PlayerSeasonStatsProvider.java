package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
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
 * <p>
 * <b>구현체</b> — {@code ApiFootballPlayerStatsProvider}(기본), {@code ManualPlayerDataProvider}(개발자 모드 수동 상장).
 * <br><b>호출하는 곳</b> — {@code ListingService.listPlayer}.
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
}
