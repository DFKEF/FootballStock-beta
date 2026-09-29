package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.dto.StatScoreData.Stat;
import com.dfkef.footballstock.player.dto.StatScoreData.StatScore;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import org.springframework.stereotype.Component;

/**
 * 스탯 점수 S 계산기 — 순수 함수 (§3.3).
 * <p>
 * 공식:
 * <pre>{@code
 * S = 출전 기본점(60분 이상 1.0 / 1~59분 0.5)
 *   + 골×8 + 도움×5
 *   + (평점 - 6.5)×2
 *   - 퇴장×4
 *   (S < 0 이면 0으로 하한)
 * }</pre>
 * 입력은 {@code player_match_stat} 한 행이다 (D45) — 이벤트를 집계해 만들지 않는다.
 * VAR 정정은 정정 유예 안에 그 행이 갱신되는 것으로 반영된다.
 * <p>
 * <b>같은 공식이 두 경로에서 다른 모양으로 쓰인다:</b>
 * <ul>
 *   <li><b>배당 정산 (경기별 정밀)</b> — 경기가 끝날 때마다 이 클래스를 호출해
 *       그 경기의 S를 계산한다. 경기별 스탯 라인이 이미 존재하므로 추가 비용 없음.
 *   <li><b>상장 백필 (시즌 집계 근사)</b> — 과거 2시즌은 경기별 호출이 아니라
 *       {@link #seasonAggregateMilli}로 같은 가중치를 시즌 집계에 적용해 ΣS를
 *       근사한다 (§3.3 백필 산정 규정: 골·도움은 대회별 합이라 오차 0, 출전점은
 *       선발×1.0+교체×0.5, 평점은 대회 평균).
 * </ul>
 * 두 진입점이 <b>한 클래스에 있는 이유가 곧 규칙이다</b>: 가중치(골 8, 도움 5,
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
 * <p>
 * <b>호출하는 곳</b> — {@link #calculateMilli}: {@code DividendService.settle}(경기 배당).
 * {@link #seasonAggregateMilli}: {@code ListingService}(상장 E[S]₀ 백필).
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
     * 5단계 배당 경로에서 테스트를 활성화하고, 백필 조립기와 가중치 상수를
     * 공유하도록 정리한다 (클래스 javadoc의 단일 출처 규칙).
     * <p>
     * 홀란드 실측: {@code (89분, 3골, 0도움, 평점 9300, 퇴장 0)}
     * → {@code base 1000, production 29600, penalty 0}, 총점 30600.
     *
     * @param stat {@code player_match_stat}에서 읽은 그 경기의 원시 스탯
     * @return S의 성분 분해 (× 1,000)
     */
    public StatScore calculateMilli(Stat stat) {
        // 출전 기본점 ×1,000: 60분 이상 1.0, 1~59분 0.5, 결장 0
        long appearanceScore =
                stat.minutes() >= 60 ? 1_000L
                        : stat.minutes() > 0 ? 500L
                        : 0L;

        // 생산 항 ×1,000: 골 8, 도움 5, 평점 (R − 6.5) × 2 — ratingMilli가 이미 ×1,000이라 (ratingMilli − 6,500) × 2가 곧 milli 값이다
        long productionScore =
                stat.goals() * 8_000L
                + stat.assists() * 5_000L
                + ((long) stat.ratingMilli() - 6_500L) * 2L;

        long penaltyScore = stat.redCards() * 4_000L;

        return new StatScore(appearanceScore, productionScore, penaltyScore);
    }

    /**
     * 대회 하나의 시즌 집계로 ΣS 성분을 근사한다 — <b>E[S]₀ 백필 전용</b> (§3.3 규정).
     * <p>
     * {@link #calculateMilli}와 같은 가중치의 집계 번역이다:
     * <pre>{@code
     * 출전점 = 선발×1.0 + 교체출전×0.5
     * 생산   = 골×8 + 도움×5 + 출전수×(평균평점−6.5)×2
     * 퇴장   = 레드카드×4
     * }</pre>
     * 반환된 성분(시즌 합)에 {@code HistoricalScoreNormalizer}가 대회별 {@code c}를
     * 곱하고, 대회별 결과를 합산해 {@code Es0Calculator}에 넘긴다.
     * <p>
     * 가중치는 {@link #calculateMilli}와 같은 정의를 사용한다 (단일 출처 규칙).
     * 배당 경로에서는 절대 호출 금지한다 (배당은 경기별 정밀만).
     *
     * @param seasonStats 대회 하나의 시즌 집계 ({@code /players} 응답 한 항목)
     * @return 시즌 합산된 S 성분 (× 1,000)
     */
    public StatScore seasonAggregateMilli(SeasonCompetitionStats seasonStats) {
        // 출전수×0.5 + 선발×0.5 = 선발×1.0 + 교체출전×0.5 (선발은 출전수에도 포함되므로)
        long appearanceScore = seasonStats.appearances() * 500L + seasonStats.lineups() * 500L;

        long productionScore = seasonStats.goals() * 8_000L
                               + seasonStats.assists() * 5_000L
                               + seasonStats.appearances()
                                 * ((long) seasonStats.avgRatingMilli() - 6_500L) * 2L;

        long penaltyScore = seasonStats.redCards() * 4_000L;

        return new StatScore(appearanceScore, productionScore, penaltyScore);

    }


}
