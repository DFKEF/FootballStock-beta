package com.dfkef.footballstock.economy.service;

import org.springframework.stereotype.Component;

/**
 * 경기 난이도 가중치 {@code w} 계산기 — 순수 함수 (D36).
 * <p>
 * 킥오프 전 1X2 decimal odds(홈승·무·원정승)에서 북메이커 마진을 제거해 확률로
 * 바꾼 뒤, 기대 승점 비율로 팀별 난이도를 산정한다:
 * <pre>{@code
 * q승 = 1/odds승, q무 = 1/odds무, q패 = 1/odds패
 * p승 = q승 / (q승 + q무 + q패)          // 마진 제거
 * 기대 승점 비율 r = p승 + p무/3
 * w = clamp(k × (1 - r), 0.5, 2.0)      // 강팀일수록 r↑ → w↓, 언더독일수록 w↑
 * }</pre>
 * 같은 odds 세 개로 홈·원정 {@code w}를 각각 계산한다 — 원정팀은 {@code (원정승, 무, 홈승)}을
 * {@code (승, 무, 패)}로 읽는다. {@code k}는 과거 odds 리플레이에서 전체 평균이 약 1이
 * 되도록 캘리브레이션하는 {@code market_config} 값이다. 공식과 {@code k}는 경기 전에
 * 공개하고 결과를 본 뒤 바꾸지 않는다.
 */
@Component
public class FixtureWeightCalculator {

    /**
     * 홈·원정 팀별 가중치 쌍. 전부 {@code × 1,000} 고정 스케일 (부동소수점 금지, D22).
     *
     * @param homeWeightMilli 홈팀 {@code w × 1,000} — 범위 [500, 2000]
     * @param awayWeightMilli 원정팀 {@code w × 1,000}
     */
    public record WeightPair(long homeWeightMilli, long awayWeightMilli) {
    }

    /**
     * 1X2 odds에서 홈·원정 팀별 {@code w}를 계산한다.
     * <p>
     * TODO Week 3: 구현 — 전 과정 정수 연산(밀리 스케일)으로, 나눗셈 반올림 위치를 명시할 것.
     *
     * @param homeWinOddsMilli 홈 승 decimal odds {@code × 1,000}
     * @param drawOddsMilli    무승부 decimal odds {@code × 1,000}
     * @param awayWinOddsMilli 원정 승 decimal odds {@code × 1,000}
     * @param kMilli           캘리브레이션 계수 {@code k × 1,000} ({@code market_config})
     * @return 홈·원정 가중치 쌍 (각각 [500, 2000]으로 클램프)
     */
    public WeightPair calculate(long homeWinOddsMilli, long drawOddsMilli, long awayWinOddsMilli, long kMilli) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
