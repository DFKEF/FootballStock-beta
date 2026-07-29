package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.service.StatScoreCalculator.StatScore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link HistoricalScoreNormalizer#adjustedTotalMilli}의 D41 불변식을 검증한다. */
class HistoricalScoreNormalizerTest {

    private final HistoricalScoreNormalizer normalizer = new HistoricalScoreNormalizer();

    @Test
    @DisplayName("리그 강도 계수는 생산 항에만 곱한다")
    void appliesCoefficientOnlyToProduction() {
        StatScore raw = new StatScore(1_000L, 29_600L, 0L);

        assertEquals(23_200L, normalizer.adjustedTotalMilli(raw, 750L));
    }

    @Test
    @DisplayName("출전 기본점과 퇴장 페널티는 계수 적용 대상이 아니다")
    void preservesAppearanceAndRedCardPenalty() {
        StatScore raw = new StatScore(1_000L, 8_000L, 4_000L);

        assertEquals(1_000L, normalizer.adjustedTotalMilli(raw, 500L));
    }

    @Test
    @DisplayName("milli 곱셈의 소수부는 내린다")
    void floorsScaledProduction() {
        StatScore raw = new StatScore(1_000L, 1L, 0L);

        assertEquals(1_000L, normalizer.adjustedTotalMilli(raw, 600L));
    }

    @Test
    @DisplayName("음수 생산 항도 0이 아닌 음의 무한대 방향으로 내린다")
    void floorsNegativeScaledProduction() {
        StatScore raw = new StatScore(3_000L, -1_201L, 0L);

        // floorDiv(-1201×600, 1000) = -721. 단순 /였다면 -720이다.
        assertEquals(2_279L, normalizer.adjustedTotalMilli(raw, 600L));
    }

    @Test
    @DisplayName("환산 후 음수가 되는 점수는 0으로 제한한다")
    void clampsAdjustedScoreToZero() {
        StatScore raw = new StatScore(1_000L, 1_000L, 4_000L);

        assertEquals(0L, normalizer.adjustedTotalMilli(raw, 600L));
    }

    @Test
    @DisplayName("셰르키 리그앙 전체 체인: 집계 199.0 × c 0.797 → ΣS* 163.881")
    void cherkiLigue1FullChain() {
        // 상장 파이프라인의 한 대회 구간 전체를 잇는다:
        // seasonAggregateMilli → coefficientFor → adjustedTotalMilli
        StatScore raw = new StatScore(26_000L, 173_000L, 0L);

        long c = normalizer.coefficientFor(CompetitionType.DOMESTIC_LEAGUE, 797L, 0L);
        assertEquals(797L, c); // 리그전은 multiplier 그대로, factor 미사용

        // 26,000 + floorDiv(173,000×797, 1000) = 26,000 + 137,881
        assertEquals(163_881L, normalizer.adjustedTotalMilli(raw, c));
    }
}
