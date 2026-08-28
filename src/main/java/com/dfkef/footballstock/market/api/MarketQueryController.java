package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.OrderbookResponse;
import com.dfkef.footballstock.market.dto.TradeResponse;
import com.dfkef.footballstock.market.service.MarketQueryService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 호가창·최근 체결 조회 API (§9.1). */
@RestController
@RequiredArgsConstructor
public class MarketQueryController {

    private final MarketQueryService marketQueryService;

    // TODO: javadoc
    @GetMapping("/api/players/{id}/orderbook")
    public OrderbookResponse getOrderBook(@PathVariable long id, @RequestParam(defaultValue = "5") long N) {
        return marketQueryService.getOrderBook(id, N);
    }

    // TODO: javadoc
    @GetMapping("/api/players/{id}/trades")
    public List<TradeResponse> getRecentTrades(@PathVariable long id) {
        return marketQueryService.getRecentTrades(id);
    }

    /*
        차트
     */

}
