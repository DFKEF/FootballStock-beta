package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;

/** {@code LiveCandleAggregator}의 실시간 1분봉 메모리 집계 계약을 검증한다. */
class LiveCandleAggregatorTest {

    private static final long PLAYER_ID = 1L;
    private static final String AGGREGATOR_CLASS_NAME =
            "com.dfkef.footballstock.market.service.LiveCandleAggregator";

    @Test
    @DisplayName("같은 1분 구간의 체결을 OHLCV로 누적하고 변경마다 version을 증가시킨다")
    void aggregatesSameMinuteTradesAndIncrementsVersion() throws ReflectiveOperationException {
        Object aggregator = createAggregator();

        aggregate(aggregator, trade(PLAYER_ID, 1_000L, 2L, "2026-07-22T10:05:10Z"));
        LiveCandleSnapshot first = snapshotAt(aggregator, PLAYER_ID, "2026-07-22T10:05:00Z");

        aggregate(aggregator, trade(PLAYER_ID, 1_010L, 3L, "2026-07-22T10:05:30Z"));
        LiveCandleSnapshot second = snapshotAt(aggregator, PLAYER_ID, "2026-07-22T10:05:00Z");

        aggregate(aggregator, trade(PLAYER_ID, 990L, 4L, "2026-07-22T10:05:50Z"));
        LiveCandleSnapshot result = snapshotAt(aggregator, PLAYER_ID, "2026-07-22T10:05:00Z");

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
    void separatesCandlesByPlayerAndExecutedMinute() throws ReflectiveOperationException {
        Object aggregator = createAggregator();

        aggregate(aggregator, trade(PLAYER_ID, 2_000L, 1L, "2026-07-22T10:06:10Z"));
        aggregate(aggregator, trade(PLAYER_ID, 1_100L, 2L, "2026-07-22T10:05:50Z"));
        aggregate(aggregator, trade(PLAYER_ID, 900L, 3L, "2026-07-22T10:05:10Z"));
        aggregate(aggregator, trade(2L, 3_000L, 4L, "2026-07-22T10:05:30Z"));

        LiveCandleSnapshot lateCandle =
                snapshotAt(aggregator, PLAYER_ID, "2026-07-22T10:05:00Z");
        LiveCandleSnapshot currentCandle =
                snapshotAt(aggregator, PLAYER_ID, "2026-07-22T10:06:00Z");
        LiveCandleSnapshot otherPlayerCandle =
                snapshotAt(aggregator, 2L, "2026-07-22T10:05:00Z");

        assertEquals(900L, lateCandle.openPrice());
        assertEquals(1_100L, lateCandle.closePrice());
        assertEquals(5L, lateCandle.volume());
        assertEquals(2_000L, currentCandle.closePrice());
        assertEquals(3_000L, otherPlayerCandle.closePrice());
    }

    @Test
    @DisplayName("선수별로 현재 봉과 최근 닫힌 봉 3개만 보관한다")
    void retainsCurrentAndThreeRecentlyClosedCandles() throws ReflectiveOperationException {
        Object aggregator = createAggregator();

        for (int minute = 0; minute < 5; minute++) {
            aggregate(aggregator, trade(
                    PLAYER_ID,
                    1_000L + minute,
                    1L,
                    "2026-07-22T10:0" + minute + ":10Z"));
        }

        Set<Instant> bucketStartSet = snapshots(aggregator, PLAYER_ID).stream()
                .map(LiveCandleSnapshot::bucketStart)
                .collect(Collectors.toSet());

        assertEquals(Set.of(
                Instant.parse("2026-07-22T10:01:00Z"),
                Instant.parse("2026-07-22T10:02:00Z"),
                Instant.parse("2026-07-22T10:03:00Z"),
                Instant.parse("2026-07-22T10:04:00Z")
        ), bucketStartSet);
    }

    private Object createAggregator() throws ReflectiveOperationException {
        Class<?> aggregatorClass = Class.forName(AGGREGATOR_CLASS_NAME);
        return aggregatorClass.getDeclaredConstructor().newInstance();
    }

    private void aggregate(Object aggregator, TradeExecutedEvent event)
            throws ReflectiveOperationException {
        Method aggregateMethod = Arrays.stream(aggregator.getClass().getMethods())
                .filter(method -> Arrays.equals(
                        method.getParameterTypes(),
                        new Class<?>[]{TradeExecutedEvent.class}))
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException(
                        "TradeExecutedEvent를 받는 public 집계 메서드가 필요합니다."));
        aggregateMethod.invoke(aggregator, event);
    }

    private LiveCandleSnapshot snapshotAt(
            Object aggregator,
            long playerId,
            String bucketStart
    ) throws ReflectiveOperationException {
        Instant expectedBucketStart = Instant.parse(bucketStart);
        return snapshots(aggregator, playerId).stream()
                .filter(snapshot -> snapshot.bucketStart().equals(expectedBucketStart))
                .findFirst()
                .orElseThrow();
    }

    private List<LiveCandleSnapshot> snapshots(Object aggregator, long playerId)
            throws ReflectiveOperationException {
        Method queryMethod = Arrays.stream(aggregator.getClass().getMethods())
                .filter(method -> Arrays.equals(
                        method.getParameterTypes(),
                        new Class<?>[]{long.class}))
                .filter(method -> List.class.isAssignableFrom(method.getReturnType()))
                .findFirst()
                .orElseThrow(() -> new NoSuchMethodException(
                        "선수별 LiveCandleSnapshot 목록을 반환하는 public 조회 메서드가 필요합니다."));
        List<?> result = (List<?>) queryMethod.invoke(aggregator, playerId);
        return result.stream()
                .map(LiveCandleSnapshot.class::cast)
                .toList();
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
