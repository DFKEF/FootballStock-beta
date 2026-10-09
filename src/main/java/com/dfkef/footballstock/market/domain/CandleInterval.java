package com.dfkef.footballstock.market.domain;

import java.time.Duration;

/**
 * 봉 굵기 — 봉 하나가 담는 시간의 길이.
 * <p>
 * 탭 대응·보관 정책·경계 규칙은 {@link PriceCandle} javadoc과 DOMAIN-MODEL-MAP §2 D 참고.
 * 상위 봉은 틱이 아니라 하위 봉에서 롤업한다.
 * <p>
 * <b>쓰는 곳</b> — {@code PriceCandle.interval}, {@code CandleAggregator}(굵기별 집계·보관 기간),
 * {@code MarketQueryController.getChartInfo}(굵기별 기본 조회 기간), {@code ChartQueryService}.
 */
public enum CandleInterval {

    /** 1분봉 — "1일" 탭. 전일(UTC)까지만 보관 */
    MIN_1(Duration.ofMinutes(1)),

    /** 15분봉 — "1주" 탭. 최근 7일만 보관 */
    MIN_15(Duration.ofMinutes(15)),

    /** 1시간봉 — "3달" 탭. 영구 보관 */
    HOUR_1(Duration.ofHours(1)),

    /** 일봉 — "1년" 탭. 영구 보관. 하루 경계 = UTC 자정 */
    DAY_1(Duration.ofDays(1)),

    /** 주봉 — "전체" 탭. 영구 보관. 주 경계 = ISO 월요일 UTC 자정 */
    WEEK_1(Duration.ofDays(7));

    private final Duration length;

    CandleInterval(Duration length) {
        this.length = length;
    }

    /**
     * 봉 하나가 담당하는 시간 길이를 반환한다.
     *
     * @return {@code [bucketStart, bucketStart + length)} 구간의 길이
     */
    public Duration length() {
        return length;
    }
}
