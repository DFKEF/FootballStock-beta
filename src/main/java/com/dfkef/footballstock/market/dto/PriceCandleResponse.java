package com.dfkef.footballstock.market.dto;

import java.time.Instant;

/**
 * 하나의 시간 구간에 대한 시가·고가·저가·종가·거래량을 담은 확정 봉.
 * <p>
 * <b>만드는 곳</b> — {@code ChartQueryService}(DB {@code PriceCandle}에서). 가격은 pt다.
 *
 * @param bucketStart 봉 구간의 시작 시각
 * @param openPrice 구간의 첫 체결가
 * @param highPrice 구간의 최고 체결가
 * @param lowPrice 구간의 최저 체결가
 * @param closePrice 구간의 마지막 체결가
 * @param volume 구간의 총 체결 수량
 */
public record PriceCandleResponse(
        Instant bucketStart,
        long openPrice,
        long highPrice,
        long lowPrice,
        long closePrice,
        long volume
) {
}
