package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.dto.AdminTradeResponse;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class AdminTradeQueryTest {
    @Test
    void tradePagePreservesParticipantOrderAndExecutionDetails() {
        TradeRepository repository = mock(TradeRepository.class);
        MarketQueryService service = new MarketQueryService(mock(OrderRepository.class), repository,
                mock(MarketConfigService.class), Clock.systemUTC());
        Trade trade = mock(Trade.class);
        when(trade.getId()).thenReturn(9L);
        when(trade.getPlayerId()).thenReturn(3L);
        when(trade.getBuyOrderId()).thenReturn(11L);
        when(trade.getSellOrderId()).thenReturn(12L);
        when(trade.getBuyerId()).thenReturn(1L);
        when(trade.getSellerId()).thenReturn(2L);
        when(trade.getPrice()).thenReturn(120L);
        when(trade.getQuantity()).thenReturn(4L);
        when(trade.getExecutedAt()).thenReturn(Instant.EPOCH);
        PageRequest request = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "id"));
        when(repository.findAdminTrades(3L, 1L, null, null, request))
                .thenReturn(new PageImpl<>(List.of(trade), request, 1));

        AdminTradeResponse.Trades response = service.getAdminTrades(3L, 1L, null, null, 0, 20);

        assertEquals(1, response.content().size());
        assertEquals(0, response.page());
        assertEquals(20, response.size());
        assertEquals(1L, response.totalElements());
        assertEquals(1, response.totalPages());
        assertEquals(new AdminTradeResponse.Trade(
                9L, 3L, 11L, 12L, 1L, 2L, 120L, 4L, Instant.EPOCH),
                response.content().getFirst());
    }
}
