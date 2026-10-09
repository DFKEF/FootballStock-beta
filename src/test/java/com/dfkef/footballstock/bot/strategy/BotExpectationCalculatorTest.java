package com.dfkef.footballstock.bot.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link BotExpectationCalculator}의 관측값·EWMA·뉴스계수 계산을 검증한다. */
class BotExpectationCalculatorTest {

    private final BotExpectationCalculator calculator = new BotExpectationCalculator();

    @Test
    @DisplayName("홀란드 예시: S 30.6 × w 0.5 ÷ E[S]0 10 = 관측 기대치 1.53")
    void calculatesObservedExpectation() {
        assertEquals(1_530L, calculator.observedSMilli(30_600L, 500L, 10_000L));
    }

    @Test
    @DisplayName("EWMA는 alpha bp만큼 새 관측값을 반영한다")
    void updatesExpectationWithEwma() {
        assertEquals(1_100L, calculator.updateEsMilli(1_000L, 1_500L, 2_000));
    }

    @Test
    @DisplayName("뉴스계수를 기대치에 곱해 milli 스케일로 환산한다")
    void appliesNewsFactor() {
        assertEquals(900L, calculator.applyNewsFactorMilli(1_000L, 900L));
    }
}
