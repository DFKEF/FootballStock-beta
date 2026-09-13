package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@code ChartQueryService}가 확정 봉과 메모리 봉을 함께 반환하는 계약을 검증한다. */
class ChartQueryServiceLiveCandleTest {

    private static final long PLAYER_ID = 1L;
    private static final Instant BUCKET_START = Instant.parse("2026-07-22T10:00:00Z");

    @Test
    @DisplayName("DB 확정 봉과 같은 구간의 메모리 수정 봉을 한 ChartResponse로 반환한다")
    void returnsClosedAndLiveCandlesTogether() throws ReflectiveOperationException {
        PriceCandleRepository priceCandleRepository = mock(PriceCandleRepository.class);
        PriceCandle closedCandle = closedCandle();
        when(priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        PLAYER_ID,
                        CandleInterval.MIN_1,
                        BUCKET_START,
                        BUCKET_START.plusSeconds(60L)))
                .thenReturn(List.of(closedCandle));

        LiveCandleAggregator liveCandleAggregator = new LiveCandleAggregator();
        liveCandleAggregator.aggregate(new TradeExecutedEvent(
                PLAYER_ID,
                1_050L,
                2L,
                BUCKET_START.plusSeconds(30L)));
        Object service = createService(priceCandleRepository, liveCandleAggregator);

        Method getChartMethod = service.getClass().getMethod(
                "getChart",
                long.class,
                CandleInterval.class,
                Instant.class,
                Instant.class
        );
        Object chartResponse = getChartMethod.invoke(
                service,
                PLAYER_ID,
                CandleInterval.MIN_1,
                BUCKET_START,
                BUCKET_START.plusSeconds(60L)
        );

        List<?> closedCandles = (List<?>) readProperty(chartResponse, "closedCandles");
        List<?> liveCandles = (List<?>) readProperty(chartResponse, "liveCandles");
        assertEquals(1_000L, readProperty(closedCandles.getFirst(), "closePrice"));
        assertEquals(1_050L, readProperty(liveCandles.getFirst(), "closePrice"));
        assertEquals(1L, readProperty(liveCandles.getFirst(), "version"));
    }

    private Object createService(
            PriceCandleRepository priceCandleRepository,
            LiveCandleAggregator liveCandleAggregator
    ) throws ReflectiveOperationException {
        return ChartQueryService.class
                .getDeclaredConstructor(
                        PriceCandleRepository.class,
                        LiveCandleAggregator.class)
                .newInstance(priceCandleRepository, liveCandleAggregator);
    }

    private PriceCandle closedCandle() {
        PriceCandle candle = mock(PriceCandle.class);
        when(candle.getPlayerId()).thenReturn(PLAYER_ID);
        when(candle.getInterval()).thenReturn(CandleInterval.MIN_1);
        when(candle.getBucketStart()).thenReturn(BUCKET_START);
        when(candle.getOpenPrice()).thenReturn(1_000L);
        when(candle.getHighPrice()).thenReturn(1_000L);
        when(candle.getLowPrice()).thenReturn(1_000L);
        when(candle.getClosePrice()).thenReturn(1_000L);
        when(candle.getVolume()).thenReturn(10L);
        return candle;
    }

    private Object readProperty(Object target, String property) throws ReflectiveOperationException {
        try {
            return target.getClass().getMethod(property).invoke(target);
        } catch (NoSuchMethodException ignored) {
            String getter = "get" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
            return target.getClass().getMethod(getter).invoke(target);
        }
    }
}
