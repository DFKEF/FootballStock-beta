package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.dto.ChartResponse;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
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
        Object service = createService(
                priceCandleRepository,
                liveCandleAggregator,
                mock(PlayerRepository.class),
                mock(TradeRepository.class));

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

    @Test
    @DisplayName("여러 선수의 최근 일봉 종가를 요청 ID 순서로 묶는다")
    void groupsSparklineClosesByRequestedPlayer() {
        PriceCandleRepository priceCandleRepository = mock(PriceCandleRepository.class);
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        TradeRepository tradeRepository = mock(TradeRepository.class);
        PriceCandleRepository.SparklineClose secondPlayerClose = mock(
                PriceCandleRepository.SparklineClose.class);
        PriceCandleRepository.SparklineClose firstPlayerClose = mock(
                PriceCandleRepository.SparklineClose.class);
        when(secondPlayerClose.getPlayerId()).thenReturn(2L);
        when(secondPlayerClose.getClosePrice()).thenReturn(2_000L);
        when(firstPlayerClose.getPlayerId()).thenReturn(1L);
        when(firstPlayerClose.getClosePrice()).thenReturn(1_000L);
        Player secondPlayer = mock(Player.class);
        Player firstPlayer = mock(Player.class);
        Trade secondPlayerTrade = mock(Trade.class);
        Trade firstPlayerTrade = mock(Trade.class);
        when(secondPlayer.getId()).thenReturn(2L);
        when(secondPlayer.getListingPrice()).thenReturn(1_500L);
        when(firstPlayer.getId()).thenReturn(1L);
        when(firstPlayer.getListingPrice()).thenReturn(900L);
        when(secondPlayerTrade.getPlayerId()).thenReturn(2L);
        when(secondPlayerTrade.getPrice()).thenReturn(2_100L);
        when(firstPlayerTrade.getPlayerId()).thenReturn(1L);
        when(firstPlayerTrade.getPrice()).thenReturn(1_100L);
        when(playerRepository.findAllById(List.of(2L, 1L)))
                .thenReturn(List.of(firstPlayer, secondPlayer));
        when(tradeRepository.findLatestByPlayerIdIn(List.of(2L, 1L)))
                .thenReturn(List.of(firstPlayerTrade, secondPlayerTrade));
        when(priceCandleRepository.findRecentDailyCloseByPlayerIdIn(
                List.of(2L, 1L), 11))
                .thenReturn(List.of(firstPlayerClose, secondPlayerClose));

        ChartQueryService service = new ChartQueryService(
                priceCandleRepository,
                new LiveCandleAggregator(),
                playerRepository,
                tradeRepository);

        List<ChartResponse.Sparkline> result = service.getSparklines(List.of(2L, 1L, 2L));

        assertEquals(List.of(2L, 1L), result.stream()
                .map(ChartResponse.Sparkline::playerId)
                .toList());
        assertEquals(List.of(1_500L, 2_000L, 2_100L), result.getFirst().closePrices());
        assertEquals(List.of(900L, 1_000L, 1_100L), result.getLast().closePrices());
    }

    private Object createService(
            PriceCandleRepository priceCandleRepository,
            LiveCandleAggregator liveCandleAggregator,
            PlayerRepository playerRepository,
            TradeRepository tradeRepository
    ) throws ReflectiveOperationException {
        return ChartQueryService.class
                .getDeclaredConstructor(
                        PriceCandleRepository.class,
                        LiveCandleAggregator.class,
                        PlayerRepository.class,
                        TradeRepository.class)
                .newInstance(priceCandleRepository, liveCandleAggregator, playerRepository, tradeRepository);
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
