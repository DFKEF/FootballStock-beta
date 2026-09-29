package com.dfkef.footballstock.player.dto;

import com.dfkef.footballstock.player.service.HistoricalScoreNormalizer;
import com.dfkef.footballstock.player.service.StatScoreCalculator;

/** {@link StatScoreCalculator}의 입력({@link Stat})과 출력({@link StatScore}) record를 모아 두는 틀. 인스턴스는 만들지 않는다. */
public final class StatScoreData {
    private StatScoreData() {
    }

    /**
     * 경기 하나의 원시 스탯 — 호출부가 {@code player_match_stat} 행을 읽어 넘긴다 (D45).
     * <p>
     * <b>만드는 곳</b> — {@code DividendService.settle}이 {@code PlayerMatchStat} 행의 다섯 값을 옮겨 만든다.
     *
     * @param minutes     출전 시간(분). 0이면 결장
     * @param goals       골 수
     * @param assists     도움 수
     * @param ratingMilli 평점 × 1,000 (예: 9.3 → 9300). 경기별 평점이 없으면
     *                    호출부가 중립값 {@code 6500}을 넣는다
     * @param redCards    퇴장 수
     */
    public record Stat(
            int minutes,
            int goals,
            int assists,
            int ratingMilli,
            int redCards
    ) {
    }

    /**
     * S의 성분 (전부 {@code × 1,000} 고정 스케일, D22 — 부동소수점 금지).
     * <p>
     * <b>스케일 주의 — 만든 메서드에 따라 의미가 다르다:</b>
     * <ul>
     *   <li>{@link StatScoreCalculator#calculateMilli}가 만들면 <b>경기 하나의 S</b>
     *       (예: 홀란드 해트트릭 경기 {@code 30600} = 30.6점)
     *   <li>{@link StatScoreCalculator#seasonAggregateMilli}가 만들면 <b>대회 하나의 시즌 합 ΣS</b>
     *       (예: 공미 한 시즌 {@code 199000} = 199점). 값이 한 자릿수 크게 보이는 건
     *       정상이며, 팀 경기수로 나눠야 E[S]₀ 스케일(수비수 2, 공미 4~5, 홀란드 10)이 된다
     * </ul>
     * 성분을 나눠 갖는 유일한 이유는 D41이 {@link #productionMilli}에만 리그 강도
     * 계수를 곱하기 때문이다. 계수 자체는 이 record가 알지 못한다.
     * 백필(§3.3)도 같은 3분할(출전점 / 생산 / 퇴장)로 시즌 합을 근사한다 —
     * 성분 경계가 바뀌면 백필 규정 표도 함께 바뀌어야 한다.
     *
     * @param appearanceBaseMilli 출전 기본점 (60분+ 1.0 / 1~59분 0.5 / 결장 0) — 리그 무관
     * @param productionMilli     골×8 + 도움×5 + (평점−6.5)×2 — 리그 의존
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
