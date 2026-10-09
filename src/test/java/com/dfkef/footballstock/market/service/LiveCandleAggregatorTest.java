package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;

/** {@code LiveCandleAggregator}의 실시간 1분봉 메모리 집계 계약을 검증한다. */
class LiveCandleAggregatorTest {

    private static final long PLAYER_ID = 1L;
    private LiveCandleAggregator aggregator;

    @BeforeEach
    void setUp() {
        aggregator = new LiveCandleAggregator();
    }

    @Test
    @DisplayName("같은 1분 구간의 체결을 OHLCV로 누적하고 변경마다 version을 증가시킨다")
    void aggregatesSameMinuteTradesAndIncrementsVersion() {
        aggregator.aggregate(trade(PLAYER_ID, 1_000L, 2L, "2026-07-22T10:05:10Z"));
        LiveCandleSnapshot first = snapshotAt(PLAYER_ID, "2026-07-22T10:05:00Z");

        aggregator.aggregate(trade(PLAYER_ID, 1_010L, 3L, "2026-07-22T10:05:30Z"));
        LiveCandleSnapshot second = snapshotAt(PLAYER_ID, "2026-07-22T10:05:00Z");

        aggregator.aggregate(trade(PLAYER_ID, 990L, 4L, "2026-07-22T10:05:50Z"));
        LiveCandleSnapshot result = snapshotAt(PLAYER_ID, "2026-07-22T10:05:00Z");

        assertEquals(first.version() + 1L, second.version());
        assertEquals(second.version() + 1L, result.version());
        assertEquals(1_000L, result.openPrice());
        assertEquals(1_010L, result.highPrice());
        assertEquals(990L, result.lowPrice());
        assertEquals(990L, result.closePrice());
        assertEquals(9L, result.volume());
    }

    @Test
    @DisplayName("playerId와 executedAt의 1분 시작 시각이 같은 체결만 한 봉으로 묶는다")
    void separatesCandlesByPlayerAndExecutedMinute() {
        aggregator.aggregate(trade(PLAYER_ID, 2_000L, 1L, "2026-07-22T10:06:10Z"));
        aggregator.aggregate(trade(PLAYER_ID, 1_100L, 2L, "2026-07-22T10:05:50Z"));
        aggregator.aggregate(trade(PLAYER_ID, 900L, 3L, "2026-07-22T10:05:10Z"));
        aggregator.aggregate(trade(2L, 3_000L, 4L, "2026-07-22T10:05:30Z"));

        LiveCandleSnapshot lateCandle =
                snapshotAt(PLAYER_ID, "2026-07-22T10:05:00Z");
        LiveCandleSnapshot currentCandle =
                snapshotAt(PLAYER_ID, "2026-07-22T10:06:00Z");
        LiveCandleSnapshot otherPlayerCandle =
                snapshotAt(2L, "2026-07-22T10:05:00Z");

        assertEquals(900L, lateCandle.openPrice());
        assertEquals(1_100L, lateCandle.closePrice());
        assertEquals(5L, lateCandle.volume());
        assertEquals(2_000L, currentCandle.closePrice());
        assertEquals(3_000L, otherPlayerCandle.closePrice());
    }

    @Test
    @DisplayName("선수별로 현재 봉과 최근 닫힌 봉 3개만 보관한다")
    void retainsCurrentAndThreeRecentlyClosedCandles() {
        for (int minute = 0; minute < 5; minute++) {
            aggregator.aggregate(trade(
                    PLAYER_ID,
                    1_000L + minute,
                    1L,
                    "2026-07-22T10:0" + minute + ":10Z"));
        }

        Set<Instant> bucketStartSet = aggregator.getSnapshots(PLAYER_ID).stream()
                .map(LiveCandleSnapshot::bucketStart)
                .collect(Collectors.toSet());

        assertEquals(Set.of(
                Instant.parse("2026-07-22T10:01:00Z"),
                Instant.parse("2026-07-22T10:02:00Z"),
                Instant.parse("2026-07-22T10:03:00Z"),
                Instant.parse("2026-07-22T10:04:00Z")
        ), bucketStartSet);
    }

    private LiveCandleSnapshot snapshotAt(
            long playerId,
            String bucketStart
    ) {
        Instant expectedBucketStart = Instant.parse(bucketStart);
        return aggregator.getSnapshots(playerId).stream()
                .filter(snapshot -> snapshot.bucketStart().equals(expectedBucketStart))
                .findFirst()
                .orElseThrow();
    }

    private TradeExecutedEvent trade(
            long playerId,
            long price,
            long quantity,
            String executedAt
    ) {
        return new TradeExecutedEvent(playerId, price, quantity, Instant.parse(executedAt));
    }
}
