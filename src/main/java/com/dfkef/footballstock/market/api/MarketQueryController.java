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

/** 호가창·체결·보유 조회 API (§9.1). */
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

    /**
     * 내 보유 종목을 조회한다.
     * <p>
     * TODO Week 2: {@code SecurityContext}에서 회원 ID를 꺼내 위임할 것.
     *
     * @return 보유 목록
     */
    @GetMapping("/api/holdings")
    public List<HoldingResponse> getMyHoldings() {
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
