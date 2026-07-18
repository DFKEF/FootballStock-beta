package com.dfkef.footballstock.player.provider;

import com.dfkef.footballstock.player.domain.CompetitionType;
import java.util.List;

/**
 * 선수의 과거 시즌 집계 스탯 소스 추상화 (§3.3 백필 산정 규정) — 상장 전용.
 * <p>
 * {@link AssociationCoefficientProvider}와 같은 이유로 인터페이스를 둔다: 어떤 외부
 * 서비스를 쓰는지를 상장 도메인이 몰라야 교체가 가능하다. 지금 후보는 API-Football
 * {@code /players?id&season}이지만, 무료 티어가 막히거나 품질이 나빠지면 구현체만
 * 갈아끼운다.
 * <p>
 * <b>경기별이 아니라 시즌 집계를 가져온다.</b> 경기별 백필은 팀-시즌당 ~50콜이라
 * MVP 로스터에 ~1,000콜(무료 쿼터로 열흘)이 들고, 집계는 선수·시즌당 1콜로 끝난다.
 * {@code c}가 경기별이 아니라 <b>대회별</b>로만 달라지기 때문에(D41) 가능한 절충이며,
 * 그 대가인 근사 오차(수 %)는 §3.3 규정 표에 명시돼 있다.
 * <p>
 * 반환값은 {@code StatScoreCalculator.SeasonStat}로 변환되어
 * {@code seasonAggregateMilli}에 들어간다. 클린시트 추정치는 이 provider가 아니라
 * 호출부(임포터)가 팀 통계와 조합해 채운다 — provider는 선수 스탯만 책임진다.
 */
public interface PlayerSeasonStatsProvider {

    /**
     * provider를 식별하는 안정적인 키를 반환한다.
     *
     * @return 예: {@code "API_FOOTBALL"} — 상장 감사 로그에 어떤 소스로 산정했는지 남긴다
     */
    String providerKey();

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
     * {@code c} 산정에 필요한 세 값({@code associationName}, {@code season},
     * {@code competitionType})을 함께 담는다. 이것이 있어야 호출부가
     * {@code league_strength_snapshot}에서 multiplier를 찾고
     * {@code HistoricalScoreNormalizer.coefficientFor}로 {@code c}를 조립할 수 있다.
     *
     * @param associationName 소속 협회(국가) 이름 — 스냅샷 조회 키 (예: {@code "Portugal"}).
     *                        UEFA 클럽 대회면 국가계수를 쓰지 않으므로 무시된다
     * @param competitionType 대회 유형 — {@code c} 분기 기준 (D41)
     * @param appearances     출전 경기 수
     * @param lineups         선발 수 (교체출전 = {@code appearances − lineups})
     * @param goals           골 합
     * @param assists         도움 합
     * @param avgRatingMilli  평균 평점 × 1,000. <b>제공하지 않는 리그면 상장 불가</b> —
     *                        1.0 등으로 대체하지 말고 명시적으로 실패시킨다 (§3.3)
     * @param redCards        레드카드 합
     * @param minutes         출전 시간 합(분) — 클린시트 추정과 검증용
     */
    record SeasonCompetitionStats(
            String associationName,
            CompetitionType competitionType,
            int appearances,
            int lineups,
            long goals,
            long assists,
            int avgRatingMilli,
            int redCards,
            int minutes
    ) {
    }
}
