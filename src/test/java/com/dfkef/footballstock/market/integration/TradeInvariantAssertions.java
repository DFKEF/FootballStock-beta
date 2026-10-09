package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.Trade;

final class TradeInvariantAssertions {

    private TradeInvariantAssertions() {
    }

    static void assertTrade(
            Trade trade, Order buyOrder, Order sellOrder, Order makerOrder,
            long buyRemainingBefore, long sellRemainingBefore
    ) {
        assertTrue(trade.getPrice() >= sellOrder.getPrice(), "sell limit");
        assertTrue(trade.getPrice() <= buyOrder.getPrice(), "buy limit");
        assertTrue(trade.getQuantity() > 0, "positive trade quantity");
        assertTrue(trade.getQuantity() <= buyRemainingBefore, "buy remaining before trade");
        assertTrue(trade.getQuantity() <= sellRemainingBefore, "sell remaining before trade");
        assertTrue(makerOrder == buyOrder || makerOrder == sellOrder, "maker belongs to trade");
        assertEquals(makerOrder.getPrice(), trade.getPrice(), "maker price");
    }
}
