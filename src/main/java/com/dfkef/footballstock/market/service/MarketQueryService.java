package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.dto.HoldingResponse;
import com.dfkef.footballstock.market.dto.OrderbookResponse;
import com.dfkef.footballstock.market.dto.TradeResponse;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 읽기 전용 조회 — 락 없음. */
@Service
@RequiredArgsConstructor
public class MarketQueryService {

    private final OrderRepository orderRepository;
    private final TradeRepository tradeRepository;
    private final HoldingRepository holdingRepository;

    public OrderbookResponse getOrderbook(long playerId) {
        // TODO Week 2: 가격별 잔량 집계 상위 N호가 (§9.1)
        throw new UnsupportedOperationException("TODO Week 2");
    }

    public List<TradeResponse> getRecentTrades(long playerId) {
        // TODO Week 2
        throw new UnsupportedOperationException("TODO Week 2");
    }

    public List<HoldingResponse> getMyHoldings(long memberId) {
        // TODO Week 2
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
