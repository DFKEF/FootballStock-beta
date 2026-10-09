package com.dfkef.footballstock.market.dto;

import java.util.List;

/**
 * 한 선수의 상위 N단계 매수·매도 호가 스냅샷.
 * <p>
 * <b>만드는 곳</b> — {@code MarketQueryService.getOrderBook}. <b>쓰는 곳</b> — {@code GET /api/players/{id}/orderbook}.
 *
 * @param bids 높은 가격부터 정렬된 매수 호가
 * @param asks 낮은 가격부터 정렬된 매도 호가
 */
public record OrderbookResponse(List<Level> bids, List<Level> asks) {

    /**
     * 같은 가격에 남아 있는 주문 수량을 합친 호가 한 단계.
     *
     * @param price 호가(pt)
     * @param quantity 해당 가격의 총 잔량(주)
     */
    public record Level(long price, long quantity) {
    }
}
