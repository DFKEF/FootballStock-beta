package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import com.dfkef.footballstock.player.dto.StatScoreData.Stat;
import com.dfkef.footballstock.player.dto.StatScoreData.StatScore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link StatScoreCalculator}의 두 진입점을 검증한다:
 * 경기별({@code calculateMilli}, 배당 경로) / 시즌 집계({@code seasonAggregateMilli}, 백필 경로).
 * 두 경로는 같은 가중치를 써야 하므로(§3.3 항등식) 같은 파일에서 나란히 검증한다.
 */
class StatScoreCalculatorTest {

    private final StatScoreCalculator calculator = new StatScoreCalculator();

    @Nested
    @DisplayName("경기별 S — calculateMilli (배당 경로)")
    class PerMatch {

        @Test
        @DisplayName("홀란드 해트트릭 실측: 89분 3골 평점 9.3 → 30.6점")
        void haalandHatTrick() {
            // FORMULAS.md §3의 워크드 예시 그대로 — 문서와 코드가 어긋나면 여기가 빨간불
            StatScore score = calculator.calculateMilli(
                    new Stat(89, 3, 0, 9_300, 0));

            assertEquals(1_000L, score.appearanceBaseMilli());   // 60분+ → 1.0
            assertEquals(29_600L, score.productionMilli());      // 3×8000 + (9300−6500)×2
            assertEquals(0L, score.redCardPenaltyMilli());
            assertEquals(30_600L, score.totalMilli());
        }

        @ParameterizedTest(name = "{2}: {0}분 출전 → 출전점 {1}")
        @CsvSource({
                "90, 1000, 풀타임",
                "60, 1000, 정확히 60분 (경계)",
                "59,  500, 59분 (경계 바로 아래)",
                " 1,  500, 막판 교체 투입",
                " 0,    0, 결장",
        })
        @DisplayName("출전 기본점: 60분 경계")
        void appearanceBoundaries(int minutes, long expected, String label) {
            StatScore score = calculator.calculateMilli(
                    new Stat(minutes, 0, 0, 6_500, 0));

            assertEquals(expected, score.appearanceBaseMilli());
        }

        @ParameterizedTest(name = "평점 {0} → 생산 기여 {1}")
        @CsvSource({
                "9300, 5600",   // (9300−6500)×2 — 홀란드
                "6500,    0",   // 정확히 기준선 (경계)
                "6400, -200",   // 기준 미달 — 음수 기여
                "5000,-3000",   // 폭망 경기 — 평점 기여 −3점
        })
        @DisplayName("평점 기여: 6.5 기준 양방향, milli끼리 뺄셈")
        void ratingBaseline(int ratingMilli, long expected) {
            // 실제로 있었던 버그의 회귀 가드: ratingMilli − 6.5로 빼면
            // 9300−6.5 = 9293.5 → 보너스 18,587로 3배 부풀었다 (2026-07-19 발견·수정)
            StatScore score = calculator.calculateMilli(
                    new Stat(90, 0, 0, ratingMilli, 0));

            assertEquals(expected, score.productionMilli());
        }

        @Test
        void assistsUseTheSameWeightForMatchAndSeason() {
            StatScore match = calculator.calculateMilli(new Stat(90, 0, 2, 6_500, 0));
            StatScore season = calculator.seasonAggregateMilli(
                    new SeasonCompetitionStats(50L, 39L, 1, 1, 0, 2, 6_500, 0, 90));
            assertEquals(10_000L, match.productionMilli());
            assertEquals(11_000L, match.totalMilli());
            assertEquals(match, season);
        }

        @Test
        @DisplayName("퇴장 경기: 45분 퇴장 → 출전 0.5 − 퇴장 4 = 음수 → 총점 0 하한")
        void redCardClampsToZero() {
            StatScore score = calculator.calculateMilli(
                    new Stat(45, 0, 0, 6_000, 1));

            assertEquals(500L, score.appearanceBaseMilli());
            assertEquals(-1_000L, score.productionMilli());
            assertEquals(4_000L, score.redCardPenaltyMilli());
            assertEquals(0L, score.totalMilli());   // max(500 − 1000 − 4000, 0)
            assertEquals(0L, new StatScore(500L, 0L, 4_000L).totalMilli());
        }
    }

    @Test
    @DisplayName("셰르키 24/25 리그앙: 30출전 22선발 8골 11도움 평점 7.4 → ΣS 199.0")
    void calculatesCherkiSeasonAggregate() {
        StatScore score = calculator.seasonAggregateMilli(
                new SeasonCompetitionStats(85L, 61L, 30, 22, 8, 11, 7_400, 0, 2_289));

        // 출전점 30×500 + 22×500        = 26,000
        // 생산   8×8000 + 11×5000
        //       + 30×(7400−6500)×2 = 64,000 + 55,000 + 54,000 = 173,000
        assertEquals(26_000L, score.appearanceBaseMilli());
        assertEquals(173_000L, score.productionMilli());
        assertEquals(199_000L, score.totalMilli());
    }

    @Test
    @DisplayName("평균평점이 기준선 6.5 미만이면 시즌 평점 항도 음수로 기여한다")
    void ratingBelowBaselineContributesNegatively() {
        StatScore score = calculator.seasonAggregateMilli(
                new SeasonCompetitionStats(42L, 39L, 30, 30, 0, 0, 6_400, 0, 2_700));

        // 평점 항 = 30×(6400−6500)×2 = −6,000
        assertEquals(30_000L, score.appearanceBaseMilli());
        assertEquals(-6_000L, score.productionMilli());
        assertEquals(24_000L, score.totalMilli());
    }

    @Test
    @DisplayName("퇴장은 페널티 성분으로 분리 — 레드카드 1장 = 4점")
    void redCardGoesToPenaltyComponent() {
        StatScore score = calculator.seasonAggregateMilli(
                new SeasonCompetitionStats(42L, 39L, 10, 10, 2, 0, 6_500, 1, 900));

        assertEquals(4_000L, score.redCardPenaltyMilli());
        // 총점 = 10×1000 + 2×8000 − 4000 = 22,000
        assertEquals(22_000L, score.totalMilli());
    }

}
