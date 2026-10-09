package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Opta 점수 차이·반감기·하한·반올림 경계를 보존한다. */
class LeagueStrengthCalculatorTest {
    private final LeagueStrengthCalculator calculator = new LeagueStrengthCalculator();

    @ParameterizedTest(name = "{3}: {0} / 최고 {1} → {2}")
    @CsvSource({
            "90000, 90000, 1000, 최고 리그",
            "77000, 90000, 500, 한 반감기",
            "64000, 90000, 250, 두 반감기",
            "50000, 90000, 200, 정책 하한",
            "89000, 90000, 948, milli 반올림",
            "91000, 90000, 1000, 음수 차이 하한"
    })
    void calculatesMultiplierAtPolicyBoundaries(long score, long maximum, long expected, String label) {
        assertEquals(expected, calculator.domesticLeagueMultiplierMilli(score, maximum));
    }
}
