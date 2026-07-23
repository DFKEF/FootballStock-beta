package com.dfkef.footballstock.bot.strategy;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link FairValueCalculator#fairPricePt(long, long)} 검증 — 공정가 = 상장가 × E[s] (BOT-DESIGN §1 공식 ①).
 * <p>
 * 스케일 규칙(DOMAIN-MODEL-MAP §3.1): pt × milli → ÷1,000이 정확히 한 번 필요하다.
 * 문서가 공정가의 나눗셈 반올림 방향은 정하지 않았으므로, 정확히 나누어떨어지는
 * 예시와 비례 관계만 명세한다.
 */
@Disabled("5단계: 봇 공정가 계산 구현 후 활성화")
class FairValueCalculatorTest {

    private final FairValueCalculator calculator = new FairValueCalculator();

    @Test
    @DisplayName("홀란드 워크드 예시: 상장가 20,000pt × E[s] 1.08 → 공정가 21,600pt")
    void haalandWorkedExample() {
        // BOT-DESIGN §1 공식 ③ 실측: E[s] = 1 + 0.15×(1.53−1) = 1.08 → 1,080milli
        // 공정가 = 20,000 × 1,080 ÷ 1,000 = 21,600 (FORMULAS §6 "약 21,600pt")
        // ÷1,000을 빠뜨리면 21,600,000이 나온다 — 스케일 이중 적용 가드를 겸한다
        assertEquals(21_600L, calculator.fairPricePt(20_000L, 1_080L));
    }

    @ParameterizedTest(name = "상장가 {0}pt → 공정가 {0}pt")
    @CsvSource({
            "20000",
            "4500",
            "999",
            "1",
    })
    @DisplayName("항등: E[s] = 1.0 (1,000milli)이면 공정가 = 상장가 그대로")
    void identityAtListingExpectation(long listingPricePt) {
        // BOT-DESIGN §1: E[s]는 상장 시 1.0에서 출발 → 상장 직후 공정가는 상장가와 같아야 한다.
        // 유한 지평(한 시즌 합산)으로 잘못 구현하면 상장가의 약 15%로 붕괴한다 (FairValueCalculator javadoc, §7.1)
        assertEquals(listingPricePt, calculator.fairPricePt(listingPricePt, 1_000L));
    }

    @ParameterizedTest(name = "뉴스 반영 후 E[s] {1}milli → 공정가 {2}pt ({3})")
    @CsvSource({
            "20000,  700, 14000, '공포형 INJURY ×0.70: 20_000×700÷1000'",
            "20000,  900, 18000, '실적봇 INJURY ×0.90: 20_000×900÷1000'",
            "20000, 1530, 30600, '기대 상향 1.53배: 20_000×1530÷1000'",
    })
    @DisplayName("E[s]가 1.0에서 벗어나면 공정가가 비례해 움직인다 (BOT-DESIGN §1 공식 ①·④)")
    void scalesProportionallyWithExpectation(long listingPricePt, long esMilli, long expectedPt, String note) {
        // 뉴스계수 표(BOT-DESIGN §1 공식 ④)의 INJURY 열을 적용한 결과가 그대로 공정가에 반영돼야 한다
        assertEquals(expectedPt, calculator.fairPricePt(listingPricePt, esMilli));
    }

    @Test
    @DisplayName("경계: E[s] = 0이면 공정가 0 — 음수·예외가 아니라 0")
    void zeroExpectationGivesZeroFairPrice() {
        // 0 × 무엇이든 = 0. 하한 경계에서 계산이 무너지지 않는지 확인
        assertEquals(0L, calculator.fairPricePt(20_000L, 0L));
    }
}
