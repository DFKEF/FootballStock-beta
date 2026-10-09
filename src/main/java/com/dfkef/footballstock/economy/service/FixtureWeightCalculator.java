package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.dto.WeightPair;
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
 * w = clamp(9/5 × (1 - r), 0.5, 2.0)    // 중립 경기의 1-r=5/9를 w=1로 정규화
 * }</pre>
 * 같은 odds 세 개로 홈·원정 {@code w}를 각각 계산한다 — 원정팀은 {@code (원정승, 무, 홈승)}을
 * {@code (승, 무, 패)}로 읽는다. 별도의 과거 odds 캘리브레이션 값은 사용하지 않는다.
 * <p>
 * <b>호출하는 곳</b> — {@code FixtureSaveService}(경기 등록·odds 저장 때 한 번). 결과는 경기 행에 동결하고 다시 계산하지 않는다.
 */
@Component
public class FixtureWeightCalculator {

    /**
     * 홈·원정 팀별 가중치 쌍. 전부 {@code × 1,000} 고정 스케일 (부동소수점 금지, D22).
     *
     * @param homeWeightMilli 홈팀 {@code w × 1,000} — 범위 [500, 2000]
     * @param awayWeightMilli 원정팀 {@code w × 1,000}
     */

    /**
     * 1X2 odds에서 홈·원정 팀별 {@code w}를 계산한다.
     * <p>
     * 전 과정 정수 연산이며 최종 가중치를 계산할 때 한 번 나누어 소수점 아래를 버린다.
     *
     * @param homeWinOddsMilli 홈 승 decimal odds {@code × 1,000}
     * @param drawOddsMilli    무승부 decimal odds {@code × 1,000}
     * @param awayWinOddsMilli 원정 승 decimal odds {@code × 1,000}
     * @return 홈·원정 가중치 쌍 (각각 [500, 2000]으로 클램프)
     */
    public WeightPair calculate(long homeWinOddsMilli, long drawOddsMilli, long awayWinOddsMilli) {
        /*
            qWin : qDraw : qLoss
            = 1 / homeWinOddsMilli : 1 / drawOddsMilli : 1 / awayWinOddsMilli
                => * (homeWinOddsMilli * drawOddsMilli * awayWinOddsMilli)
            = drawOddsMilli * awayWinOddsMilli : homeWinOddsMilli * awayWinOddsMilli : homeWinOddsMilli * drawOddsMilli

            이게 가능한 이유:
            어차피 이건 비율을 나타내는 것이기 때문.
         */
        long qWin = drawOddsMilli * awayWinOddsMilli;
        long qDraw = homeWinOddsMilli * awayWinOddsMilli;
        long qLoss = homeWinOddsMilli * drawOddsMilli;

        // 세 비율의 합 — 확률로 바꿀 때의 분모다. 이것으로 나누면 북메이커 마진이 사라진다.
        long z = qWin + qDraw + qLoss;

        /*
            r: 기대 승점 비율
            p = q / z를 먼저 계산하면 정수 나눗셈 결과가 0이 되므로 분자와 분모를 따로 유지한다.
            rHome = (3 * qWin + qDraw) / (3 * z)
            rAway = (3 * qLoss + qDraw) / (3 * z): 원정팀 관점에서는 qLoss가 승리 확률 비율이다.
         */
        long expectedPointRatioDenominator = 3L * z;

        long homeExpectedPointRatioNumerator = 3L * qWin + qDraw;
        long awayExpectedPointRatioNumerator = 3L * qLoss + qDraw;

        // d: 난이도 원값
        long homeDifficultyNumerator = expectedPointRatioDenominator - homeExpectedPointRatioNumerator;
        long awayDifficultyNumerator = expectedPointRatioDenominator - awayExpectedPointRatioNumerator;

        // w = 9/5 × d, d = 분자 ÷ 분모. ×1,000까지 먼저 곱하고 마지막에 한 번만 나눠 내림한 뒤 [500, 2000]으로 자른다.
        long homeWeightMilli = Math.clamp(
                9_000L * homeDifficultyNumerator / (5L * expectedPointRatioDenominator), 500L, 2_000L);
        long awayWeightMilli = Math.clamp(
                9_000L * awayDifficultyNumerator / (5L * expectedPointRatioDenominator), 500L, 2_000L);

        return new WeightPair(homeWeightMilli, awayWeightMilli);
    }
}
