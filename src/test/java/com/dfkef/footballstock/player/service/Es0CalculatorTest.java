package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link Es0Calculator}의 2시즌 MVP 계산 계약을 검증한다. */
class Es0CalculatorTest {

    private final Es0Calculator calculator = new Es0Calculator();

    @Test
    @DisplayName("두 시즌 평균을 70:30으로 통분해 계산한다")
    void calculatesWeightedAverageAcrossTwoSeasons() {
        long result = calculator.calculateMilli(300_000L, 50, 200_000L, 40);

        assertEquals(5_700L, result);
    }

    @Test
    @DisplayName("나눗셈은 통분 후 마지막에 한 번만 내린다")
    void floorsOnlyAfterCombiningBothSeasons() {
        long result = calculator.calculateMilli(10_001L, 3, 10_001L, 2);

        assertEquals(3_833L, result);
    }

    @Test
    @DisplayName("계산 결과가 0.5 미만이면 500 milli 하한을 적용한다")
    void clampsToMinimumBaseline() {
        assertEquals(500L, calculator.calculateMilli(1_000L, 10, 1_000L, 10));
        assertEquals(500L, calculator.calculateMilli(0L, 10, 0L, 10));
    }

    @Test
    void doesNotCapAHighBaseline() {
        assertEquals(50_000L, calculator.calculateMilli(500_000L, 10, 500_000L, 10));
    }

    @Test
    @DisplayName("두 시즌 경기 수는 모두 양수여야 한다")
    void rejectsNonPositiveTeamGames() {
        assertThrows(IllegalArgumentException.class,
                () -> calculator.calculateMilli(10_000L, 0, 10_000L, 10));
        assertThrows(IllegalArgumentException.class,
                () -> calculator.calculateMilli(10_000L, 10, 10_000L, -1));
    }

    @Test
    @DisplayName("시즌별 환산점수 합계는 음수일 수 없다")
    void rejectsNegativeAdjustedScoreSums() {
        assertThrows(IllegalArgumentException.class,
                () -> calculator.calculateMilli(-1L, 10, 10_000L, 10));
        assertThrows(IllegalArgumentException.class,
                () -> calculator.calculateMilli(10_000L, 10, -1L, 10));
    }
}
