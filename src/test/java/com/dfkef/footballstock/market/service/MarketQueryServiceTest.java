package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.dto.TradeResponse;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.time.Instant;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link MarketQueryService} — 호가창·체결 조회 (§9.1).
 * <p>
 * 엔티티는 getter를 스텁한 mock으로 준비하고, 리포지토리가 보장한 최근 체결 순서를
 * 서비스가 그대로 응답에 반영하는지 검증한다.
 */
class MarketQueryServiceTest {

    @Test
    void todayVolumeUsesUtcDayBounds() {
        MarketQueryService fixedService = new MarketQueryService(orderRepository, tradeRepository,
                marketConfigService, Clock.fixed(Instant.parse("2026-07-22T23:30:00Z"), ZoneOffset.UTC));
        TradeRepository.PlayerVolume row = mock(TradeRepository.PlayerVolume.class);
        when(row.getPlayerId()).thenReturn(PLAYER_ID);
        when(row.getVolume()).thenReturn(17L);
        when(tradeRepository.findVolumeByPlayerIdInAndExecutedAtBetween(
                List.of(PLAYER_ID), Instant.parse("2026-07-22T00:00:00Z"),
                Instant.parse("2026-07-23T00:00:00Z"))).thenReturn(List.of(row));

        assertEquals(Map.of(PLAYER_ID, 17L), fixedService.getTodayVolumes(List.of(PLAYER_ID)));
    }

    private static final long PLAYER_ID = 1L;
    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private final MarketQueryService service =
            new MarketQueryService(orderRepository, tradeRepository, marketConfigService, java.time.Clock.systemUTC());

    private Trade tradeOf(long price, long quantity, Instant executedAt) {
        Trade trade = mock(Trade.class);
        when(trade.getPlayerId()).thenReturn(PLAYER_ID);
        when(trade.getPrice()).thenReturn(price);
        when(trade.getQuantity()).thenReturn(quantity);
        when(trade.getExecutedAt()).thenReturn(executedAt);
        return trade;
    }

    @Nested
    @DisplayName("getRecentTrades — 최근 체결 이력")
    class RecentTrades {

        @Test
        @DisplayName("최근 체결 50건 조회 결과를 최신순 그대로 (price, quantity, executedAt)로 변환한다")
        void mapsRecentTrades() {
            // given — 리포지토리 파생 쿼리(findTop50…OrderByIdDesc)가 이미 최신순을 보장한다
            Instant t2 = Instant.parse("2026-07-22T10:05:00Z");
            Instant t1 = Instant.parse("2026-07-22T10:00:00Z");
            Trade latestTrade = tradeOf(5_030L, 10L, t2);
            Trade previousTrade = tradeOf(5_000L, 3L, t1);
            when(tradeRepository.findTop50ByPlayerIdOrderByIdDesc(PLAYER_ID))
                    .thenReturn(List.of(latestTrade, previousTrade));

            // when
            List<TradeResponse> responses = service.getRecentTrades(PLAYER_ID);

            // then — 순서 유지 + 필드 그대로. 재정렬·필터링은 이 계층의 일이 아니다
            assertEquals(2, responses.size());
            assertEquals(new TradeResponse(5_030L, 10L, t2), responses.get(0));
            assertEquals(new TradeResponse(5_000L, 3L, t1), responses.get(1));
        }

        @Test
        @DisplayName("체결 이력이 없으면 빈 목록 — null 아님")
        void emptyHistory() {
            when(tradeRepository.findTop50ByPlayerIdOrderByIdDesc(PLAYER_ID)).thenReturn(List.of());

            assertEquals(List.of(), service.getRecentTrades(PLAYER_ID));
        }
    }

}
