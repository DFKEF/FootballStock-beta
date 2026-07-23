package com.dfkef.footballstock.player.service;

import org.springframework.stereotype.Component;

/**
 * 리그 강도 multiplier 계산기 — 순수 함수 (D41).
 * <pre>{@code
 * c_league = clamp((국가 UEFA 계수 ÷ UEFA 계수 1위 리그의 계수)^0.5, 0.60, 1.00)
 * }</pre>
 * <b>지수는 0.5(제곱근)다.</b> 초안의 4제곱근은 이적 전후 실측 28건에서 기각됐다 —
 * 근거였던 "제곱근은 프랑스 이하가 하한에 몰린다"가 사실이 아니었고(프랑스 √ = 0.751,
 * 하한 0.60 근처도 아님), 제곱근 + 생산항 한정 조합만이 구 규칙 대비 유의한
 * 예측 개선을 보였다(MAE 0.227 → 0.201).
 * <p>
 * 이 multiplier는 {@link HistoricalScoreNormalizer}에서 <b>생산 항에만</b> 곱해진다 —
 * 출전 기본점은 리그와 무관하므로 제외한다 (D41).
 */
@Component
public class LeagueStrengthCalculator {

    /**
     * 국내 리그 multiplier를 계산한다.
     * <p>
     * 비율 → 제곱근 → {@code [600, 1000]} clamp.
     * <p>
     * 무차원 비율과 제곱근만 임시 {@code double}로 계산하고 즉시 milli {@code long}으로
     * 반올림해 동결한다. D22의 부동소수점 금지는 거래 기록을 흐르는 금액에 대한 규칙이며,
     * 스냅샷에 한 번 찍고 끝나는 이 계수는 예외로 허용한다 —
     * {@code Math.sqrt}는 IEEE 754가 정확 반올림을 강제해 플랫폼 무관하게 결정론적이다.
     * <p>
     * 하한 {@code 600}은 제곱근에서 계수비 0.36 미만일 때 작동한다(4제곱근에서는 0.13 미만).
     *
     * @param countryCoefficientMilli 국가 원본 계수 × 1,000
     * @param topLeagueCoefficientMilli 해당 시즌 UEFA 계수 1위 리그의 원본 계수 × 1,000
     * @return multiplier × 1,000 ({@code [600, 1000]})
     */
    public long domesticLeagueMultiplierMilli(long countryCoefficientMilli, long topLeagueCoefficientMilli) {

        if (countryCoefficientMilli <= 0 || topLeagueCoefficientMilli <= 0) {
            throw new IllegalArgumentException("UEFA coefficient must be positive");
        }

        if (countryCoefficientMilli > topLeagueCoefficientMilli) {
            throw new IllegalArgumentException(
                    "Country coefficient cannot exceed the top league coefficient"
            );
        }

        double ratio = (double) countryCoefficientMilli / topLeagueCoefficientMilli;

        long cLeagueMilli = Math.round(Math.sqrt(ratio) * 1_000L);

        return Math.clamp(cLeagueMilli, 600L, 1_000L);
    }
}
