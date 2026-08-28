package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.dto.PriceCandleResponse;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 저장된 확정 봉을 차트 응답으로 변환한다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChartQueryService {

    private final PriceCandleRepository priceCandleRepository;

    /** 선수·봉 굵기·기간에 맞는 확정 봉을 시간순으로 반환한다. */
    public List<PriceCandleResponse> getCandles(
            long playerId,
            CandleInterval interval,
            Instant from,
            Instant to
    ) {
        return priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        playerId,
                        interval,
                        from,
                        to)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    private PriceCandleResponse toResponse(PriceCandle candle) {
        return new PriceCandleResponse(
                candle.getBucketStart(),
                candle.getOpenPrice(),
                candle.getHighPrice(),
                candle.getLowPrice(),
                candle.getClosePrice(),
                candle.getVolume());
    }
}
