package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.player.service.StatScoreCalculator.SeasonStat;
import com.dfkef.footballstock.player.service.StatScoreCalculator.StatScore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link StatScoreCalculator#seasonAggregateMilli}의 백필 집계 계약을 검증한다 (§3.3). */
class StatScoreCalculatorTest {

    private final StatScoreCalculator calculator = new StatScoreCalculator();

    @Test
    @DisplayName("셰르키 24/25 리그앙: 30출전 22선발 8골 11도움 평점 7.4 → ΣS 199.0")
    void calculatesCherkiSeasonAggregate() {
        StatScore score = calculator.seasonAggregateMilli(
                new SeasonStat(30, 22, 8, 11, 7_400, 0, 0));

        // 출전점 30×500 + 22×500        = 26,000
        // 생산   8×8000 + 11×5000
        //       + 30×max(7400−6500,0)×2 = 64,000 + 55,000 + 54,000 = 173,000
        assertEquals(26_000L, score.appearanceBaseMilli());
        assertEquals(173_000L, score.productionMilli());
        assertEquals(199_000L, score.totalMilli());
    }

    @Test
    @DisplayName("평균평점이 기준선 6.5 미만이면 평점 항은 0 — 음수 아님")
    void ratingBelowBaselineContributesZero() {
        StatScore score = calculator.seasonAggregateMilli(
                new SeasonStat(30, 30, 0, 0, 6_400, 0, 0));

        // 평점 항이 30×(6400−6500)×2 = −6000이 되면 안 된다. max(…, 0)이 막아야 한다.
        assertEquals(30_000L, score.appearanceBaseMilli());
        assertEquals(0L, score.productionMilli());
    }

    @Test
    @DisplayName("CS 추정치는 이미 milli — 가중치 2를 그대로 곱한다 (×2000이면 1000배 사고)")
    void cleanSheetEstimateIsAlreadyMilli() {
        // 살리바형: 팀 CS 14 × (27/38) ≈ 9.947회 → 9947 milli
        StatScore score = calculator.seasonAggregateMilli(
                new SeasonStat(27, 27, 0, 0, 6_500, 0, 9_947L));

        // CS 항 = 9947 × 2 = 19,894 (19.894점). 실제로 있었던 ×2000 버그의 회귀 가드.
        assertEquals(19_894L, score.productionMilli());
    }

    @Test
    @DisplayName("퇴장은 페널티 성분으로 분리 — 레드카드 1장 = 4점")
    void redCardGoesToPenaltyComponent() {
        StatScore score = calculator.seasonAggregateMilli(
                new SeasonStat(10, 10, 2, 0, 6_500, 1, 0));

        assertEquals(4_000L, score.redCardPenaltyMilli());
        // 총점 = 10×1000 + 2×8000 − 4000 = 22,000
        assertEquals(22_000L, score.totalMilli());
    }

    @Test
    @DisplayName("StatScore.totalMilli는 0 하한 — 성분 합이 음수여도 0 (D27)")
    void totalClampsAtZero() {
        assertEquals(0L, new StatScore(500L, 0L, 4_000L).totalMilli());
    }

    @Test
    @DisplayName("홀란드 해트트릭 성분 검산: base 1000 + production 29600 = 30600")
    void haalandComponentsSumCorrectly() {
        // calculateMilli(경기별)는 Week 3 구현 — 여기서는 성분 합산 계약만 고정해둔다.
        assertEquals(30_600L, new StatScore(1_000L, 29_600L, 0L).totalMilli());
    }
}
