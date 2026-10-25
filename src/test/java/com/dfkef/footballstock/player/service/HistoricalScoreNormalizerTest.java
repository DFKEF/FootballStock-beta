package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.dto.StatScoreData.StatScore;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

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
    void normalizesCherkiSeasonAggregate() {
        // 상장 파이프라인의 한 대회 구간 전체를 잇는다:
        // seasonAggregateMilli → coefficientFor → adjustedTotalMilli
        StatScore raw = new StatScoreCalculator().seasonAggregateMilli(
                new SeasonCompetitionStats(85L, 61L, 30, 22, 8, 11, 7_400, 0, 2289));

        long c = normalizer.coefficientFor(CompetitionType.DOMESTIC_LEAGUE, 797L, 0L);
        assertEquals(797L, c); // 리그전은 multiplier 그대로, factor 미사용

        // 26,000 + floorDiv(173,000×797, 1000) = 26,000 + 137,881
        assertEquals(163_881L, normalizer.adjustedTotalMilli(raw, c));
    }

    @ParameterizedTest
    @EnumSource(value = CompetitionType.class, names = {"DOMESTIC_CUP_PRIMARY", "DOMESTIC_CUP_SECONDARY", "DOMESTIC_SUPER_CUP"})
    @DisplayName("국내 컵은 국내 리그 강도와 대회 factor를 함께 적용하고 내림한다")
    void domesticCupCombinesLeagueStrengthAndCompetitionFactor(CompetitionType competitionType) {
        assertEquals(677L, normalizer.coefficientFor(
                competitionType, 797L, 850L));
    }

    @ParameterizedTest
    @EnumSource(
            value = CompetitionType.class,
            names = {
                    "UEFA_CHAMPIONS_LEAGUE",
                    "UEFA_EUROPA_LEAGUE",
                    "UEFA_CONFERENCE_LEAGUE",
                    "UEFA_SUPER_CUP",
                    "CONMEBOL_LIBERTADORES",
                    "AFC_CHAMPIONS_LEAGUE",
                    "CAF_CHAMPIONS_LEAGUE",
                    "CONCACAF_CHAMPIONS_CUP",
                    "OFC_CHAMPIONS_LEAGUE", "FIFA_CLUB_WORLD_CUP"
            }
    )
    @DisplayName("대륙 클럽대항전은 소속 국내 리그 강도를 무시하고 대회 factor만 사용한다")
    void continentalCompetitionUsesOnlyCompetitionFactor(CompetitionType competitionType) {
        assertEquals(1_100L, normalizer.coefficientFor(
                competitionType, 500L, 1_100L));
    }

    @ParameterizedTest(name = "domesticLeagueStrength={0}")
    @ValueSource(longs = {200L, 1_000L})
    @DisplayName("UEFA 슈퍼컵 factor 1.0은 국내 리그 강도와 무관하게 성과 11점을 유지한다")
    void uefaSuperCupKeepsItsOwnFactor(long domesticLeagueStrength) {
        StatScore raw = new StatScoreCalculator().seasonAggregateMilli(
                new SeasonCompetitionStats(47L, 531L, 1, 1, 1, 0, 7_500, 0, 90));

        long coefficient = normalizer.coefficientFor(
                CompetitionType.UEFA_SUPER_CUP, domesticLeagueStrength, 1_000L);

        assertEquals(1_000L, coefficient);
        assertEquals(11_000L, normalizer.adjustedTotalMilli(raw, coefficient));
    }

    @Test
    @DisplayName("E[S]0 제외 대회가 계수 계산까지 들어오면 실패한다")
    void excludedCompetitionMustBeFilteredBeforeNormalization() {
        assertThrows(IllegalStateException.class, () -> normalizer.coefficientFor(
                CompetitionType.EXCLUDED_FROM_ES0, 797L, 1_000L));
    }
}
