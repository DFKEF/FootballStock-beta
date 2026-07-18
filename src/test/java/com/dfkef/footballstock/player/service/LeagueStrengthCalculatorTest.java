package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link LeagueStrengthCalculator}의 제곱근·clamp 계약을 검증한다. */
class LeagueStrengthCalculatorTest {

    private final LeagueStrengthCalculator calculator = new LeagueStrengthCalculator();

    @Test
    @DisplayName("해당 시즌 UEFA 계수 1위 리그는 1.0이다")
    void topLeagueMultiplierIsOne() {
        assertEquals(1_000L, calculator.domesticLeagueMultiplierMilli(106_641L, 106_641L));
    }

    @Test
    @DisplayName("국가계수 비율에 제곱근을 적용해 milli로 반올림한다")
    void appliesSquareRootAndRoundsToMilli() {
        assertEquals(750L, calculator.domesticLeagueMultiplierMilli(56_250L, 100_000L));
    }

    @Test
    @DisplayName("제곱근 결과가 0.60 미만이면 600 milli 하한을 적용한다")
    void clampsToMinimumLeagueStrength() {
        assertEquals(600L, calculator.domesticLeagueMultiplierMilli(25_000L, 100_000L));
    }

    @Test
    @DisplayName("UEFA 원본 계수는 모두 양수여야 한다")
    void rejectsNonPositiveCoefficients() {
        assertThrows(IllegalArgumentException.class,
                () -> calculator.domesticLeagueMultiplierMilli(0L, 100_000L));
        assertThrows(IllegalArgumentException.class,
                () -> calculator.domesticLeagueMultiplierMilli(10_000L, -1L));
    }

    @Test
    @DisplayName("일반 국가계수는 해당 시즌 1위 계수를 초과할 수 없다")
    void rejectsCoefficientAboveTopLeague() {
        assertThrows(IllegalArgumentException.class,
                () -> calculator.domesticLeagueMultiplierMilli(100_001L, 100_000L));
    }

    @Test
    @DisplayName("셰르키 실측: 리그앙 baseYear 2025 (73.093/115.196) → 797")
    void ligue1BaseYear2025() {
        // kassiesa.net 실측 계수. √(0.63451) = 0.79657 → 797.
        // 구 4제곱근 규칙이면 892가 나온다 — D41 개정(제곱근) 회귀 가드를 겸한다.
        assertEquals(797L, calculator.domesticLeagueMultiplierMilli(73_093L, 115_196L));
    }
}
