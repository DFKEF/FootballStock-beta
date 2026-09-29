package com.dfkef.footballstock.market.dto;

import java.time.Instant;

/**
 * 메모리에서 집계한 1분봉 한 개를 조회·전송 계층에 전달하는 출력값.
 * <p>
 * <b>만드는 곳</b> — {@code LiveCandleAggregator}.
 * <b>쓰는 곳</b> — {@code ChartQueryService}(차트 최초 조회의 {@code liveCandles}), {@code LiveCandlePublisher}({@code /topic/players/{playerId}/candles}로 전송).
 * 같은 봉이면 {@code version}이 큰 쪽이 최신이다.
 *
 * @param playerId 대상 선수 종목 ID
 * @param bucketStart 봉이 담당하는 1분 구간의 UTC 시작 시각
 * @param openPrice 구간 첫 체결가(pt)
 * @param highPrice 구간 최고 체결가(pt)
 * @param lowPrice 구간 최저 체결가(pt)
 * @param closePrice 구간 마지막 체결가(pt)
 * @param volume 구간 체결 수량 합계
 * @param version 봉 값이 바뀔 때마다 증가하는 변경 번호
 */
public record LiveCandleSnapshot(
        long playerId,
        Instant bucketStart,
        long openPrice,
        long highPrice,
        long lowPrice,
        long closePrice,
        long volume,
        long version
) {
}
