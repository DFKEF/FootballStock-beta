package com.dfkef.footballstock.market.dto;

import java.util.List;

/** 상위 N호가 스냅샷 (§9.1). */
public record OrderbookResponse(List<Level> bids, List<Level> asks) {

    public record Level(long price, long quantity) {
    }
}
