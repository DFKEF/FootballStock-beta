package com.dfkef.footballstock.economy.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.economy.service.FixtureWeightCalculator.WeightPair;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link FixtureWeightCalculator} — 경기 난이도 가중치 {@code w}의 스펙 (TDD RED, Week 3).
 * <p>
 * 오라클은 전부 FORMULAS.md §4와 D36의 손계산이다. 특히 맨시티-입스위치 실측
 * odds(B365 1.08/12/21)는 D36 "데이터 소스 검증"에 문서화된 수치이며, 문서가
 * {@code w = 0.5}(홈)를 명시한다.
 * <p>
 * 문서가 최종 나눗셈의 반올림 방향은 정하지 않았으므로, 정확히 계산되는 값과 clamp,
 * 관점 전환, 마진 제거 성질만 명세한다.
 */
@Disabled("5단계: 경기 배당 odds 가중치 구현 후 활성화")
class FixtureWeightCalculatorTest {

    private final FixtureWeightCalculator calculator = new FixtureWeightCalculator();

    @Test
    @DisplayName("맨시티-입스위치 실측 odds(1.08/12/21): 압도적 강팀 홈은 하한 0.5로 클램프")
    void manCityHomeClampsToFloor() {
        // D36 실측: B365H=1.08, B365D=12, B365A=21 → 문서 명시 w=0.5 (홈)
        // 손계산(교차곱 통분, 밀리 스케일은 비율에서 약분):
        //   q승 ∝ o무×o패 = 12000×21000 = 252,000,000
        //   q무 ∝ o승×o패 =  1080×21000 =  22,680,000
        //   q패 ∝ o승×o무 =  1080×12000 =  12,960,000
        //   N = 287,640,000
        //   r = (3×252,000,000 + 22,680,000) / (3×287,640,000)
        //     = 778,680,000 / 862,920,000 ≈ 0.90238   (문서의 r=0.90)
        //   1−r ≈ 0.09762 → k=1.0 → 원값 0.0976 → clamp 하한 → 0.5
        WeightPair pair = calculator.calculate(1_080L, 12_000L, 21_000L, 1_000L);

        assertEquals(500L, pair.homeWeightMilli());
    }

    @Test
    @DisplayName("완전 대칭 odds(3.0/3.0/3.0): 홈·원정 동일, k=1.8이면 정확히 w=1.000")
    void symmetricOddsGiveEqualWeights() {
        // 손계산: 마진 제거 후 p승=p무=p패=1/3
        //   r = 1/3 + (1/3)/3 = 4/9,  1−r = 5/9
        //   w = 1.8 × 5/9 = 1.0 정확 (나머지 없는 나눗셈 — 반올림 무관 오라클)
        WeightPair pair = calculator.calculate(3_000L, 3_000L, 3_000L, 1_800L);

        assertEquals(1_000L, pair.homeWeightMilli());
        assertEquals(1_000L, pair.awayWeightMilli());
    }

    @ParameterizedTest(name = "k={0} → w={1} (경계 그 값, 클램프 발동 직전)")
    @CsvSource({
            " 900,  500",   // 0.9 × 5/9 = 0.5 정확 — 하한 경계값
            "3600, 2000",   // 3.6 × 5/9 = 2.0 정확 — 상한 경계값
    })
    @DisplayName("클램프 경계값: 계산 결과가 정확히 0.5/2.0이면 그 값 그대로")
    void clampBoundaryExactValues(long kMilli, long expectedMilli) {
        // 대칭 odds라 1−r = 5/9 (위 테스트의 손계산 재사용). 경계 '그 값'은
        // 잘리는 쪽/안 잘리는 쪽 어느 구현이든 같은 결과여야 한다.
        WeightPair pair = calculator.calculate(3_000L, 3_000L, 3_000L, kMilli);

        assertEquals(expectedMilli, pair.homeWeightMilli());
        assertEquals(expectedMilli, pair.awayWeightMilli());
    }

    @Test
    @DisplayName("극단 odds + 큰 k: 홈은 하한 500, 원정은 상한 2000으로 양쪽 클램프")
    void extremeOddsClampBothSides() {
        // 맨시티 odds에 k=3.0:
        //   홈:   3.0 × 0.09762 ≈ 0.2929 → 하한 0.5로 상승 클램프
        //   원정: 3.0 × 0.92866 ≈ 2.7860 → 상한 2.0으로 하강 클램프
        // Math.max만 쓰고 상한을 빠뜨리면 원정 쪽이 2786으로 빨간불 (§3 방어 코드 분기)
        WeightPair pair = calculator.calculate(1_080L, 12_000L, 21_000L, 3_000L);

        assertEquals(500L, pair.homeWeightMilli());
        assertEquals(2_000L, pair.awayWeightMilli());
    }

    @Test
    @DisplayName("관점 전환 항등식: 홈·원정 odds를 맞바꾸면 두 가중치도 맞바뀐다")
    void perspectiveFlipIdentity() {
        // 같은 경기를 반대편 팀 입장에서 등록한 것과 같아야 한다 — 원정 계산이
        // 승↔패를 제대로 뒤집어 읽는지에 대한 성질 검증 (D36 홈·원정 적용)
        WeightPair original = calculator.calculate(1_080L, 12_000L, 21_000L, 1_000L);
        WeightPair flipped = calculator.calculate(21_000L, 12_000L, 1_080L, 1_000L);

        assertEquals(original.homeWeightMilli(), flipped.awayWeightMilli());
        assertEquals(original.awayWeightMilli(), flipped.homeWeightMilli());
    }

    @Test
    @DisplayName("북메이커 마진 제거: odds를 비례 축소해도(마진만 증가) w는 동일")
    void bookmakerMarginIsRemoved() {
        // 마진 없는 공정 odds (2.0/4.0/4.0): Σ(1/o) = 0.5+0.25+0.25 = 1.0
        //   홈:   r = 0.5 + 0.25/3 = 7/12, 1−r = 5/12, w = 1.5 × 5/12 = 0.625 정확
        //   원정: r = 0.25 + 0.25/3 = 1/3, 1−r = 2/3,  w = 1.5 × 2/3  = 1.000 정확
        // 전 odds를 0.9배 (1.8/3.6/3.6, 마진 11%): 정규화가 마진을 제거하므로
        // 확률·r·w 전부 동일해야 한다
        WeightPair fair = calculator.calculate(2_000L, 4_000L, 4_000L, 1_500L);
        WeightPair margined = calculator.calculate(1_800L, 3_600L, 3_600L, 1_500L);

        assertEquals(625L, fair.homeWeightMilli());
        assertEquals(1_000L, fair.awayWeightMilli());
        assertEquals(fair.homeWeightMilli(), margined.homeWeightMilli());
        assertEquals(fair.awayWeightMilli(), margined.awayWeightMilli());
    }
}
