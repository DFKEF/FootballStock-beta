package com.dfkef.footballstock.player.service;

import org.springframework.stereotype.Component;

/**
 * 스탯 점수 S 계산기 — 순수 함수 (§3.3).
 * <p>
 * 공식:
 * <pre>{@code
 * S = 출전 기본점(60분 이상 1.0 / 1~59분 0.5)
 *   + 골×8 + 도움×5
 *   + 클린시트×2   (그 경기 라인업 포지션이 DF 이고, 60분 이상 출전, 팀 무실점 — D27/D33)
 *   + max(평점 - 6.5, 0)×2
 *   - 퇴장×4
 *   (S < 0 이면 0으로 하한)
 * }</pre>
 * 입력은 "유효 이벤트 집합"(supersede 체인의 말단, §5) — VAR로 취소된 골은
 * 이미 걸러져서 들어온다.
 * <p>
 * <b>같은 공식이 두 경로에서 다른 모양으로 쓰인다:</b>
 * <ul>
 *   <li><b>배당 정산 (경기별 정밀)</b> — 경기가 끝날 때마다 이 클래스를 호출해
 *       그 경기의 S를 계산한다. 이벤트가 어차피 경기 단위로 들어오므로 추가 비용 없음.
 *   <li><b>상장 백필 (시즌 집계 근사)</b> — 과거 2시즌은 경기별 호출이 아니라
 *       {@link #seasonAggregateMilli}로 같은 가중치를 시즌 집계에 적용해 ΣS를
 *       근사한다 (§3.3 백필 산정 규정: 골·도움은 대회별 합이라 오차 0, 출전점은
 *       선발×1.0+교체×0.5, 평점은 대회 평균, DF 클린시트는 팀 CS × 출전율.
 *       실측 오차 수 % — 규정 표 참조).
 * </ul>
 * 두 진입점이 <b>한 클래스에 있는 이유가 곧 규칙이다</b>: 가중치(골 8, 도움 5, CS 2,
 * 평점 2·기준 6.5, 퇴장 4, 60분 규칙)의 정의는 여기가 유일한 출처다. 분자(배당 S)와
 * 분모(E[S]₀)는 같은 자로 재야 하므로(§3.3 균일 수익률 항등식) 두 메서드는 같은
 * 가중치 상수를 공유해 구현한다.
 * <p>
 * 소속이 {@code economy}가 아니라 {@code player}인 이유: 배당 정산(economy)과
 * 상장 백필(player, D41)이 같은 공식 정의를 쓰는데, economy → player 의존은
 * 이미 존재하므로(D40) 여기 두면 순환 의존이 생기지 않는다.
 * <p>
 * <b>이 클래스는 대회 이름도 리그 강도 계수 {@code c}도 모른다.</b> 경기 하나의
 * 원시 스탯을 점수로 바꾸는 것이 전부이며, {@code c} 적용은 상장 전용인
 * {@link HistoricalScoreNormalizer}의 책임이다 (D41).
 */
@Component
public class StatScoreCalculator {

    /**
     * 경기 하나의 스탯 점수 S를 <b>성분으로 분해해</b> 계산한다.
     * <p>
     * 총점만 반환하면 안 되는 이유 (D41): 상장 경로가 리그 강도 {@code c}를
     * <b>생산 항에만</b> 곱해야 하는데, 총점만 받으면 리그와 무관한 출전 기본점까지
     * 함께 곱해진다. 실제 배당 경로는 {@link StatScore#totalMilli()}만 쓴다.
     * <p>
     * TODO Week 3: 본체 구현. 가중치는 인라인 리터럴이 아니라 public 상수로 —
     * 백필 조립기(상장 경로)가 같은 상수를 참조해야 한다 (클래스 javadoc의
     * 단일 출처 규칙).
     * <p>
     * 홀란드 실측: {@code (89분, 3골, 0도움, FORWARD, 팀실점 1, 평점 9300, 퇴장 0)}
     * → {@code base 1000, production 29600, penalty 0}, 총점 30600.
     *
     * @param stat 유효 이벤트 집합에서 집계된 그 경기의 원시 스탯
     * @return S의 성분 분해 (× 1,000)
     */
    public StatScore calculateMilli(Stat stat) {
        long appearanceScore =
                stat.minutes() >= 60 ? 1_000L
                        : stat.minutes() > 0 ? 500L
                        : 0L;

        long productionScore =
                stat.goals() * 8_000L + stat.assists() * 5_000L;

        // Runs if the player was played as a defender and over 60 minutes.
        if(stat.position() == MatchPosition.DEFENDER && stat.minutes() >= 60 && stat.teamGoalsConceded() == 0) {
            productionScore += 2_000L;
        }

        productionScore += ((long) Math.max(stat.ratingMilli() - 6_500, 0)) * 2L;

        long penaltyScore = stat.redCards() * 4_000L;

        return new StatScore(appearanceScore, productionScore, penaltyScore);
    }

    /**
     * 대회 하나의 시즌 집계로 ΣS 성분을 근사한다 — <b>E[S]₀ 백필 전용</b> (§3.3 규정).
     * <p>
     * {@link #calculateMilli}와 같은 가중치의 집계 번역이다:
     * <pre>{@code
     * 출전점 = 선발×1.0 + 교체출전×0.5
     * 생산   = 골×8 + 도움×5 + 클린시트 추정×2 + 출전수×max(평균평점−6.5, 0)×2
     * 퇴장   = 레드카드×4
     * }</pre>
     * 반환된 성분(시즌 합)에 {@code HistoricalScoreNormalizer}가 대회별 {@code c}를
     * 곱하고, 대회별 결과를 합산해 {@code Es0Calculator}에 넘긴다.
     * <p>
     * TODO Week 1: 본체 구현 — 가중치 상수를 {@link #calculateMilli}와 공유할 것
     * (단일 출처 규칙). 배당 경로에서는 절대 호출 금지 (배당은 경기별 정밀만).
     *
     * @param seasonStat 대회 하나의 시즌 집계 (/players 응답 한 항목 + CS 추정치)
     * @return 시즌 합산된 S 성분 (× 1,000)
     */
    public StatScore seasonAggregateMilli(SeasonStat seasonStat) {
        long appearanceScore = seasonStat.appearances() * 500L + seasonStat.lineups() * 500L;

        long productionScore = seasonStat.goals() * 8_000L
                               + seasonStat.assists() * 5_000L
                               + seasonStat.estimatedCleanSheetsMilli() * 2L
                               + seasonStat.appearances()
                                 * Math.max(seasonStat.avgRatingMilli() - 6_500, 0) * 2L;

        long penaltyScore = seasonStat.redCards() * 4_000L;

        return new StatScore(appearanceScore, productionScore, penaltyScore);

    }

    /**
     * 대회 하나의 시즌 집계 — API-Football {@code /players} 응답의 {@code statistics[]}
     * 한 항목에서 만든다 (§3.3 백필 산정 규정).
     *
     * @param appearances               출전 경기 수
     * @param lineups                   선발 수 (교체출전 = appearances − lineups)
     * @param goals                     시즌 골 합
     * @param assists                   시즌 도움 합
     * @param avgRatingMilli            대회 평균평점 × 1,000 — 없으면 상장 자체가 불가
     *                                  (평점 제공 리그만 상장, §3.3)
     * @param redCards                  시즌 레드카드 합
     * @param estimatedCleanSheetsMilli DF만: 팀 클린시트 × (본인 60분+ 출전 ÷ 팀 경기수) × 1,000.
     *                                  호출부(임포터)가 {@code teams/statistics}로 계산.
     *                                  비DF는 0
     */
    public record SeasonStat(
            int appearances,
            int lineups,
            long goals,
            long assists,
            int avgRatingMilli,
            int redCards,
            long estimatedCleanSheetsMilli
    ) {
    }

    /**
     * 경기 하나의 원시 스탯 — 호출부가 유효 이벤트 집합(supersede 말단)에서 집계해 넘긴다.
     * <p>
     * 클린시트 판정 재료({@code position}, {@code teamGoalsConceded})를 그대로 받아
     * 판정 로직을 이 클래스 안에 둔다 — 백필 근사(§3.3)와 정밀 판정이 어긋날 때
     * 기준이 되는 쪽이 여기다.
     *
     * @param minutes           출전 시간(분). 0이면 결장
     * @param goals             골 수
     * @param assists           도움 수
     * @param position          <b>그 경기 라인업 포지션</b> — {@code player.position}
     *                          (표시용 메타데이터)이 아니다 (D33, 포변 선수 일관)
     * @param teamGoalsConceded 그 경기 팀 실점 (경기 전체 기준)
     * @param ratingMilli       평점 × 1,000 (예: 9.3 → 9300)
     * @param redCards          퇴장 수
     */
    public record Stat(
            int minutes,
            int goals,
            int assists,
            MatchPosition position,
            int teamGoalsConceded,
            int ratingMilli,
            int redCards
    ) {
    }

    /** 그 경기 라인업 기준 포지션 (D33) — 클린시트 적격성은 {@code DEFENDER}만. */
    public enum MatchPosition {
        GOALKEEPER,
        DEFENDER,
        MIDFIELDER,
        FORWARD
    }

    /**
     * S의 성분 (전부 {@code × 1,000} 고정 스케일, D22 — 부동소수점 금지).
     * <p>
     * <b>스케일 주의 — 만든 메서드에 따라 의미가 다르다:</b>
     * <ul>
     *   <li>{@link #calculateMilli}가 만들면 <b>경기 하나의 S</b>
     *       (예: 홀란드 해트트릭 경기 {@code 30600} = 30.6점)
     *   <li>{@link #seasonAggregateMilli}가 만들면 <b>대회 하나의 시즌 합 ΣS</b>
     *       (예: 공미 한 시즌 {@code 199000} = 199점). 값이 한 자릿수 크게 보이는 건
     *       정상이며, 팀 경기수로 나눠야 E[S]₀ 스케일(수비수 2, 공미 4~5, 홀란드 10)이 된다
     * </ul>
     * 성분을 나눠 갖는 유일한 이유는 D41이 {@link #productionMilli}에만 리그 강도
     * 계수를 곱하기 때문이다. 계수 자체는 이 record가 알지 못한다.
     * 백필(§3.3)도 같은 3분할(출전점 / 생산 / 퇴장)로 시즌 합을 근사한다 —
     * 성분 경계가 바뀌면 백필 규정 표도 함께 바뀌어야 한다.
     *
     * @param appearanceBaseMilli 출전 기본점 (60분+ 1.0 / 1~59분 0.5 / 결장 0) — 리그 무관
     * @param productionMilli     골×8 + 도움×5 + 클린시트×2 + max(평점−6.5,0)×2 — 리그 의존
     * @param redCardPenaltyMilli 퇴장×4 — 규율 벌점이라 리그 무관
     */
    public record StatScore(long appearanceBaseMilli, long productionMilli,
                            long redCardPenaltyMilli) {

        /**
         * 성분을 합쳐 최종 S를 만든다 — <b>D27의 0 하한이 정의된 유일한 지점</b>.
         * <p>
         * 하한 0만 있고 상한은 없다 (D26/D27) — 한쪽 경계이므로 {@code Math.max}를 쓴다.
         * 환산점수 {@code S*}를 만드는 {@link HistoricalScoreNormalizer#adjustedTotalMilli}도
         * 내부에서 이 메서드를 호출하므로, 하한 규칙이 두 곳으로 갈라지지 않는다.
         *
         * @return 경기별 경로면 {@code S × 1,000}, 시즌 집계 경로면 {@code ΣS × 1,000}
         */
        public long totalMilli() {
            return Math.max(appearanceBaseMilli + productionMilli - redCardPenaltyMilli, 0L);
        }
    }
}
