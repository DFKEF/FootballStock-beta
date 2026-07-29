package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link LeagueStrengthCalculator}의 Opta 점수 차이·반감기·clamp 계약을 검증한다. */
class LeagueStrengthCalculatorTest {

    private final LeagueStrengthCalculator calculator = new LeagueStrengthCalculator();

    @Test
    @DisplayName("전체 Opta 스냅샷의 최고점 리그는 1.0이다")
    void topLeagueMultiplierIsOne() {
        assertEquals(1_000L,
                calculator.domesticLeagueMultiplierMilli(90_000L, 90_000L));
    }

    @Test
    @DisplayName("Opta 점수가 13점 낮으면 생산 가치가 절반이다")
    void halvesAfterThirteenPointGap() {
        assertEquals(500L,
                calculator.domesticLeagueMultiplierMilli(77_000L, 90_000L));
    }

    @Test
    @DisplayName("Opta 점수가 26점 낮으면 생산 가치는 0.25다")
    void quartersAfterTwoHalfLives() {
        assertEquals(250L,
                calculator.domesticLeagueMultiplierMilli(64_000L, 90_000L));
    }

    @Test
    @DisplayName("점수 차이 계산 결과가 0.20 미만이면 200 milli 하한을 적용한다")
    void clampsToPolicyMinimum() {
        assertEquals(200L,
                calculator.domesticLeagueMultiplierMilli(50_000L, 90_000L));
    }

    @Test
    @DisplayName("milli 점수 차이를 적용한 뒤 가장 가까운 milli로 반올림한다")
    void roundsMultiplierToMilli() {
        assertEquals(948L,
                calculator.domesticLeagueMultiplierMilli(89_000L, 90_000L));
    }

    @Test
    @DisplayName("리그 점수가 전달된 최고점보다 높으면 점수 차이를 0으로 본다")
    void clampsNegativeGapToZero() {
        assertEquals(1_000L,
                calculator.domesticLeagueMultiplierMilli(91_000L, 90_000L));
    }
}
