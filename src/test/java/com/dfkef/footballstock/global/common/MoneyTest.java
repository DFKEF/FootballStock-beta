package com.dfkef.footballstock.global.common;

// assertEquals 등 단언(assertion) 메서드를 이름만으로 쓰기 위한 static import.
// 이게 없으면 매번 Assertions.assertEquals(...)로 써야 한다.
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Money 순수 함수 단위 테스트 (§6.4 피라미드 ① — DB·Spring 없이 밀리초).
 * <p>
 * 클래스·메서드에 {@code public}이 없다: JUnit 5는 이를 요구하지 않는다.
 * 각 테스트의 뼈대는 given(준비) → when(실행) → then(검증) 3단계다.
 */
class MoneyTest {

    // @Nested: 관련 테스트를 안쪽 클래스로 묶는다. 실행 결과가 메서드별로 그룹져 읽기 쉽다.
    @Nested
    @DisplayName("수수료는 올림(ceil)이다")
    class FeeCeil {

        @Test
        @DisplayName("나누어떨어지면 그대로")
        void exactDivision() {
            // given: 400 unit에 0.25%(25bp) → 400×25/10000 = 1.0 (딱 떨어짐)
            long amount = 400L;
            // when
            long fee = Money.feeCeilUnit(amount, 25);
            // then: assertEquals(기대값, 실제값) 순서 — 기대가 먼저다
            assertEquals(1L, fee);
        }

        @Test
        @DisplayName("나머지가 있으면 무조건 올린다 — 올림 검증의 핵심")
        void remainderRoundsUp() {
            // 401×25/10000 = 1.0025 → 올림하면 2.
            // 만약 구현이 실수로 그냥 정수 나눗셈(버림)이면 1이 나와 이 테스트가 빨간불이 된다.
            // 즉 이 한 케이스가 "올림이 맞는가"를 가르는 경계값이다.
            assertEquals(2L, Money.feeCeilUnit(401L, 25));
        }

        @Test
        @DisplayName("금액이 0이면 수수료도 0")
        void zeroAmount() {
            assertEquals(0L, Money.feeCeilUnit(0L, 25));
        }

        @Test
        @DisplayName("수수료 부과 금액은 음수일 수 없다")
        void negativeAmountIsRejected() {
            assertThrows(IllegalArgumentException.class,
                    () -> Money.feeCeilUnit(-1L, 25));
        }
    }

    @Nested
    @DisplayName("주당 배당은 내림(floor)이다")
    class DividendFloor {

        @Test
        @DisplayName("홀란드 해트트릭: S=30.6, D=4.0pt → 122.4pt")
        void haalandHatTrick() {
            // given: statScoreMilli = 30.6×1000, dividendUnit = 4.0pt = 4000unit
            // when
            long perShare = Money.dividendPerShareFloorUnit(30_600L, 4_000L);
            // then: 30600×4000/1000 = 122400 unit (= 122.4pt). 스파이크 결과와 일치.
            assertEquals(122_400L, perShare);
        }

        @Test
        @DisplayName("나머지가 있으면 무조건 버린다 — 내림 검증의 핵심")
        void remainderRoundsDown() {
            // 30601×1333 = 40,791,133 → /1000 = 40791.133 → 내림하면 40791.
            assertEquals(40_791L, Money.dividendPerShareFloorUnit(30_601L, 1_333L));
        }

        @Test
        @DisplayName("주당 배당이 1unit 미만이면 0으로 소실된다 (D22 유망주 사례)")
        void subUnitVanishes() {
            // S=0.5(500milli), D=1unit → 500/1000 = 0.5 → 내림 0.
            // 주당은 0이라도 배당 단가 D를 크게 잡은 유망주는 보유량×에서 살아난다.
            assertEquals(0L, Money.dividendPerShareFloorUnit(500L, 1L));
        }
    }

    // @ParameterizedTest: 같은 로직을 여러 입력으로 반복 검증. @CsvSource의 각 줄이 한 번의 실행이다.
    // 표 형태라 "입력 → 기대값" 대응이 한눈에 보인다. 위의 개별 @Test와 같은 걸 압축한 형태.
    @Nested
    @DisplayName("pt ↔ unit 변환")
    class Conversion {

        @ParameterizedTest(name = "{0}pt → {1}unit")
        @CsvSource({
                "0, 0",
                "1, 1000",
                "20000, 20000000"  // 홀란드 상장가
        })
        void ptToUnit(long pt, long expectedUnit) {
            assertEquals(expectedUnit, Money.ptToUnit(pt));
        }

        @ParameterizedTest(name = "{0}unit → {1}pt (내림)")
        @CsvSource({
                "999, 0",     // 1pt 미만은 버림
                "1000, 1",
                "1999, 1",    // 1.999pt → 1pt
                "2000, 2"
        })
        void unitToPtFloor(long unit, long expectedPt) {
            assertEquals(expectedPt, Money.unitToPtFloor(unit));
        }
    }
}
