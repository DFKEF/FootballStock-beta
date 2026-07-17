package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.HoldingResponse;
import com.dfkef.footballstock.market.dto.OrderbookResponse;
import com.dfkef.footballstock.market.dto.TradeResponse;
import com.dfkef.footballstock.market.service.MarketQueryService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class MarketQueryController {

    private final MarketQueryService marketQueryService;

    @GetMapping("/api/players/{id}/orderbook")
    public OrderbookResponse getOrderbook(@PathVariable long id) {
        return marketQueryService.getOrderbook(id);
    }

    @GetMapping("/api/players/{id}/trades")
    public List<TradeResponse> getRecentTrades(@PathVariable long id) {
        return marketQueryService.getRecentTrades(id);
    }

    @GetMapping("/api/holdings")
    public List<HoldingResponse> getMyHoldings() {
        // TODO Week 2: SecurityContext에서 memberId
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
