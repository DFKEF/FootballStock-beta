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

/** 호가창·체결·보유 조회 — 읽기 전용이라 락을 잡지 않는다. */
@Service
@RequiredArgsConstructor
public class MarketQueryService {

    private final OrderRepository orderRepository;
    private final TradeRepository tradeRepository;
    private final HoldingRepository holdingRepository;

    /**
     * 상위 N호가 스냅샷을 조회한다 (§9.1).
     * <p>
     * TODO Week 2: 가격별 잔량을 집계해 상위 N개만 반환.
     *
     * @param playerId 조회할 선수 ID
     * @return 매수·매도 호가창
     */
    public OrderbookResponse getOrderbook(long playerId) {
        throw new UnsupportedOperationException("TODO Week 2");
    }

    /**
     * 최근 체결 이력을 조회한다.
     * <p>
     * TODO Week 2: 구현.
     *
     * @param playerId 조회할 선수 ID
     * @return 최근 체결 목록
     */
    public List<TradeResponse> getRecentTrades(long playerId) {
        throw new UnsupportedOperationException("TODO Week 2");
    }

    /**
     * 내 보유 종목을 조회한다.
     * <p>
     * TODO Week 2: 구현.
     *
     * @param memberId 조회할 회원 ID
     * @return 보유 목록
     */
    public List<HoldingResponse> getMyHoldings(long memberId) {
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
