package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.dto.LiveCandleSnapshot;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Service;

/**
 * <p><strong>커밋된 체결을 선수·UTC 1분 구간별 메모리 봉으로 집계한다.</strong></p>
 *
 * <p>체결 하나가 커밋될 때마다 집계 결과를 비우지 않는다.<br>
 * 같은 1분 안에 커밋된 여러 체결을 하나의 봉으로 계속 누적해야 하기 때문이다.</p>
 *
 * <p>선수마다 진행 중인 현재 봉과 최근에 닫힌 봉 3개, 총 4개만 보관한다.<br>
 * 다섯 번째 봉이 생기면 시간상 가장 오래된 봉 하나를 제거한다.</p>
 * <p>최근에 닫힌 봉은 늦게 커밋된 체결을 {@code executedAt}이 속한 원래 봉에 반영하기 위해 남겨 둔다.</p>
 *
 * <p>집계 결과는 메모리 상태이므로 애플리케이션 재시작 시 사라진다.</p>
 *
 * <p><b>호출하는 곳</b> — {@code AfterCommitTradeEventListener}({@code aggregate}), {@code ChartQueryService}({@code getSnapshots}),
 * {@code LiveCandlePublisher}({@code getAllSnapshots}).</p>
 */
@Service
public class LiveCandleAggregator {

    private static final int RETAINED_CANDLE_COUNT = 4;
    private static final long MINUTE_SECONDS = 60L;

    private final ConcurrentMap<Long, NavigableMap<Instant, CandleValues>>
            candleMapByPlayerId = new ConcurrentHashMap<>();

    /**
     * <p><strong>체결 시각이 속한 1분봉을 갱신한다.</strong></p>
     * 늦게 도착한 체결도 현재 봉에 섞지 않고 원래 시간의 봉에 반영한다.<br>
     * 갱신 후 봉이 4개를 넘으면 가장 오래된 봉부터 제거한다.
     *
     * @param event 커밋된 체결 정보
     */
    public void aggregate(TradeExecutedEvent event) {
        Instant bucketStart = bucketStart(event.executedAt());

        // 같은 선수의 봉 교체와 보관 범위 정리를 한 번의 원자적 변경으로 처리한다.
        candleMapByPlayerId.compute(event.playerId(), (playerId, currentCandleMap) -> {
            // 기존 Map을 고치지 않고 복사본을 고쳐 교체한다. 읽는 쪽은 락 없이 불변 Map을 본다.
            NavigableMap<Instant, CandleValues> updatedCandleMap =
                    currentCandleMap == null ?
                            new TreeMap<>() : new TreeMap<>(currentCandleMap);

            CandleValues currentValues = updatedCandleMap.get(bucketStart);
            CandleValues updatedValues = currentValues == null
                    ? CandleValues.from(event)
                    : currentValues.add(event);
            updatedCandleMap.put(bucketStart, updatedValues);

            // 가장 최신인 현재 봉 하나와 그 직전의 닫힌 봉 세 개만 남긴다.
            while (updatedCandleMap.size() > RETAINED_CANDLE_COUNT) {
                updatedCandleMap.pollFirstEntry();
            }
            return Collections.unmodifiableNavigableMap(updatedCandleMap);
        });
    }

    /**
     * <h4>선수 한 명의 메모리 봉을 오래된 구간부터 조회한다.</h4>
     *
     * @param playerId 조회할 선수 종목 ID
     * @return 시간순으로 정렬된 현재 봉과 최근 닫힌 봉 목록. 최대 4개다.
     */
    public List<LiveCandleSnapshot> getSnapshots(long playerId) {
        NavigableMap<Instant, CandleValues> candleMap = candleMapByPlayerId.get(playerId);
        if (candleMap == null) {
            return List.of();
        }

        return candleMap.entrySet().stream()
                .map(entry -> entry.getValue().toSnapshot(playerId, entry.getKey()))
                .toList();
    }

    /**
     * 메모리에 남아 있는 모든 선수의 봉을 조회한다.
     * 실시간 전송 계층이 변경된 봉을 찾을 때 사용하며 순서는 보장하지 않는다.
     *
     * @return 선수별 현재 봉과 최근 닫힌 봉 전체
     */
    public List<LiveCandleSnapshot> getAllSnapshots() {
        return candleMapByPlayerId.entrySet().stream()
                .flatMap(playerEntry -> playerEntry.getValue().entrySet().stream()
                        .map(candleEntry -> candleEntry.getValue().toSnapshot(
                                playerEntry.getKey(),
                                candleEntry.getKey())))
                .toList();
    }

    /** 체결 시각을 UTC 1분 구간의 시작 시각으로 내린다. */
    private Instant bucketStart(Instant executedAt) {
        long bucketEpochSecond = Math.floorDiv(
                executedAt.getEpochSecond(),
                MINUTE_SECONDS) * MINUTE_SECONDS;
        return Instant.ofEpochSecond(bucketEpochSecond);
    }

    /*
        record
     */

    /** 시간순 시가·종가와 가격 범위·누적 거래량을 보관하는 불변 값이다. */
    private record CandleValues(
            long openPrice,
            Instant openedAt,
            long highPrice,
            long lowPrice,
            long closePrice,
            Instant closedAt,
            long volume,
            long version
    ) {

        /** 첫 체결로 새 봉을 시작한다. */
        private static CandleValues from(TradeExecutedEvent event) {
            return new CandleValues(
                    event.price(),
                    event.executedAt(),
                    event.price(),
                    event.price(),
                    event.price(),
                    event.executedAt(),
                    event.quantity(),
                    1L);
        }

        /** 체결 시각을 기준으로 시가·종가를 고르고 새 봉 값으로 교체한다. */
        private CandleValues add(TradeExecutedEvent event) {
            // 커밋 순서가 체결 순서와 다를 수 있어, 시가·종가는 도착 순서가 아니라 체결 시각으로 고른다.
            boolean isEarlierTrade = event.executedAt().isBefore(openedAt);
            boolean isLaterTrade = event.executedAt().isAfter(closedAt);

            return new CandleValues(
                    isEarlierTrade ? event.price() : openPrice,
                    isEarlierTrade ? event.executedAt() : openedAt,
                    Math.max(highPrice, event.price()),
                    Math.min(lowPrice, event.price()),
                    isLaterTrade ? event.price() : closePrice,
                    isLaterTrade ? event.executedAt() : closedAt,
                    Math.addExact(volume, event.quantity()),
                    Math.incrementExact(version));
        }

        /** 내부 누적값을 조회·전송용 불변 스냅샷으로 바꾼다. */
        private LiveCandleSnapshot toSnapshot(long playerId, Instant bucketStart) {
            return new LiveCandleSnapshot(
                    playerId,
                    bucketStart,
                    openPrice,
                    highPrice,
                    lowPrice,
                    closePrice,
                    volume,
                    version);
        }
    }
}
