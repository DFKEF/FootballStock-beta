package com.dfkef.footballstock.market.domain;

/** §4.1 주문 수명주기: NEW → [PARTIALLY_FILLED]* → FILLED | CANCELLED */
public enum OrderStatus {
    NEW, PARTIALLY_FILLED, FILLED, CANCELLED
}
