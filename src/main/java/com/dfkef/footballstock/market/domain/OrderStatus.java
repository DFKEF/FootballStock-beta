package com.dfkef.footballstock.market.domain;

/**
 * §4.1 주문 수명주기: NEW → [PARTIALLY_FILLED]* → FILLED | CANCELLED
 * <p>
 * {@code NEW}·{@code PARTIALLY_FILLED}가 호가창에 남아 체결될 수 있는 활성 주문이고, {@code FILLED}·{@code CANCELLED}는 끝 상태다.
 */
public enum OrderStatus {
    NEW, PARTIALLY_FILLED, FILLED, CANCELLED
}
