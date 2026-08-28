package com.dfkef.footballstock.market.dto;

import java.time.Instant;

/** 시가·고가·저가·종가·거래량을 담은 차트의 확정 봉 한 개. */
public record PriceCandleResponse(
        Instant bucketStart,
        long openPrice,
        long highPrice,
        long lowPrice,
        long closePrice,
        long volume
) {
}
