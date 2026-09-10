package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.dto.ChartResponse;
import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import com.dfkef.footballstock.market.dto.PriceCandleResponse;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** DB 확정 봉과 메모리에서 수정 중인 1분봉을 차트 응답으로 조립한다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChartQueryService {

    private final PriceCandleRepository priceCandleRepository;
    private final LiveCandleAggregator liveCandleAggregator;

    /**
     * 선수·봉 굵기·기간에 맞는 확정 봉과 메모리 봉을 함께 반환한다.
     * 메모리 집계는 1분봉만 보관하므로 다른 봉 굵기의 {@code liveCandles}는 빈 목록이다.
     *
     * @param playerId 조회할 선수 종목 ID
     * @param interval 조회할 봉 굵기
     * @param from 조회 시작 시각
     * @param to 조회 종료 시각
     * @return 확정 봉과 메모리 수정 가능 봉
     */
    public ChartResponse getChart(
            long playerId,
            CandleInterval interval,
            Instant from,
            Instant to
    ) {
        // DB에 저장된 확정 봉을 요청 기간의 시간순으로 조회한다.
        List<PriceCandleResponse> closedCandleList = priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        playerId,
                        interval,
                        from,
                        to)
                .stream()
                .map(this::toResponse)
                .toList();

        // 실시간 집계 대상인 1분봉만 요청 기간에 맞춰 함께 반환한다.
        List<LiveCandleSnapshot> liveCandleList = interval == CandleInterval.MIN_1
                ? liveCandleAggregator.getSnapshots(playerId).stream()
                        .filter(candle -> !candle.bucketStart().isBefore(from))
                        .filter(candle -> !candle.bucketStart().isAfter(to))
                        .toList()
                : List.of();

        return new ChartResponse(closedCandleList, liveCandleList);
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
