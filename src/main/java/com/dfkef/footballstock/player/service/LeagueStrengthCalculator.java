package com.dfkef.footballstock.player.service;

import org.springframework.stereotype.Component;

/**
 * Opta 리그 점수 차이를 출력 환산율로 바꾸는 순수 계산기(D41).
 * <pre>{@code
 * scoreGap = max(0, 전체 Opta 원본 최고점 - 해당 리그 점수)
 * c = clamp(0.5 ^ (scoreGap / 13.0), 0.20, 1.00)
 * }</pre>
 * {@code 13.0}은 반감기다. 최고점보다 13점 낮을 때 생산 가치를 절반으로,
 * 26점 낮을 때 4분의 1로 환산한다. 이적 전후 28건의 실측 최적값 12.93을
 * 반올림했으며 12~14점은 최적 대비 1% 안이다.
 * <p>
 * 하한 {@code 0.20}은 실측값이 아니라 관측 범위 밖 외삽을 제한하는 제품
 * 정책값이다. 계산된 multiplier는 {@link HistoricalScoreNormalizer}에서 골·도움·평점
 * 같은 생산 항에만 적용하고 출전 기본점과 퇴장 페널티에는 적용하지 않는다.
 * <p>
 * <b>호출하는 곳</b> — {@code LeagueCatalogImporter}(스냅샷 행을 만들 때 리그마다). 상장 계산은 이 계산기를 부르지 않고 저장된 값을 읽는다.
 */
@Component
public class LeagueStrengthCalculator {

    private static final double HALF_LIFE_SCORE_MILLI = 13_000.0;
    private static final long MIN_MULTIPLIER_MILLI = 200L;
    private static final long MAX_MULTIPLIER_MILLI = 1_000L;

    /**
     * 국내 리그의 출력 환산율을 계산한다.
     * <p>
     * 입력 점수는 Opta power rating에 공통으로 ×1,000한 값이다. 점수 차이를
     * 반감기 공식에 넣은 뒤 한 번만 반올림하고 {@code [200, 1000]}으로 clamp한다.
     * {@code topScoreMilli}는 크로스워크·분류 전 전체 Opta 원본 CSV에서 구한
     * 최고점이어야 한다.
     *
     * @param leagueScoreMilli 해당 리그 Opta power rating × 1,000
     * @param topScoreMilli 전체 Opta 원본 스냅샷의 최고 power rating × 1,000
     * @return 출력 환산율 × 1,000 ({@code [200, 1000]})
     */
    public long domesticLeagueMultiplierMilli(long leagueScoreMilli, long topScoreMilli) {
        long scoreGapMilli = Math.max(0L, topScoreMilli - leagueScoreMilli);
        // 지수 계산만 double로 하고 곧바로 반올림해 milli long으로 확정한다(저장·누적은 정수만).
        double multiplier = Math.pow(0.5, scoreGapMilli / HALF_LIFE_SCORE_MILLI);
        long multiplierMilli = Math.round(multiplier * 1_000L);

        return Math.clamp(
                multiplierMilli,
                MIN_MULTIPLIER_MILLI,
                MAX_MULTIPLIER_MILLI
        );
    }
}
