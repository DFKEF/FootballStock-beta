package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.Trade;
import org.junit.jupiter.api.Test;
import org.opentest4j.AssertionFailedError;

class TradeInvariantAssertionsTest {

    @Test
    void rejectsTradeBelowSellLimit() {
        Order buyOrder = Order.builder().price(7_500L).build();
        Order sellOrder = Order.builder().price(7_125L).build();
        Trade invalidTrade = Trade.builder().price(6_624L).quantity(1L).build();

        AssertionFailedError error = assertThrows(AssertionFailedError.class,
                () -> TradeInvariantAssertions.assertTrade(
                        invalidTrade, buyOrder, sellOrder, buyOrder, 1L, 1L));
        assertTrue(error.getMessage().contains("sell limit"));
    }
}
