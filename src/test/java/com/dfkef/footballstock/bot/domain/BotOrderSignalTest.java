package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import static org.junit.jupiter.api.Assertions.*;

import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class BotOrderSignalTest {
    private static final Instant NOW = Instant.parse("2026-10-01T00:00:00Z");

    @Test
    void linksBeforeMatchingAndCannotPlaceWithoutLink() {
        BotOrderSignal signal = pending();
        assertNotNull(signal);
        assertNull(signal.getOrderId());
        assertThrows(IllegalStateException.class, () -> signal.placed(NOW));
        signal.link(41L, NOW);
        assertEquals(BotOrderSignalStatus.PENDING, signal.getStatus());
        assertEquals(41L, signal.getOrderId());
        signal.placed(NOW);
        assertEquals(BotOrderSignalStatus.PLACED, signal.getStatus());
        assertThrows(IllegalStateException.class, () -> signal.link(42L, NOW));
    }

    @Test
    void definitiveRejectionCannotBeLinkedOrRevived() {
        BotOrderSignal signal = pending();
        assertNotNull(signal);
        signal.reject(BotDecisionReason.INSUFFICIENT_BALANCE, NOW);
        assertEquals(BotOrderSignalStatus.REJECTED, signal.getStatus());
        assertEquals(BotDecisionReason.INSUFFICIENT_BALANCE, signal.getEndReason());
        assertThrows(IllegalStateException.class, () -> signal.link(42L, NOW.plusSeconds(3600)));
        signal.invalidate(BotDecisionReason.RATING_BOUNDARY, NOW.plusSeconds(3600));
        assertEquals(BotOrderSignalStatus.REJECTED, signal.getStatus());
    }

    @Test
    void invalidationKeepsOriginalOrderConnectionAndFixedIntent() {
        BotOrderSignal signal = pending();
        assertNotNull(signal);
        signal.link(41L, NOW);
        signal.placed(NOW);
        signal.invalidate(BotDecisionReason.BOUNDARY_CROSSED, NOW.plusSeconds(5));
        assertEquals(BotOrderSignalStatus.INVALIDATED, signal.getStatus());
        assertEquals(41L, signal.getOrderId());
        assertEquals(10_200L, signal.getPricePt());
        assertEquals(5L, signal.getQuantity());
        assertEquals(52_000_000L, signal.getBudgetUnit());
    }

    private BotOrderSignal pending() {
        return BotOrderSignal.create(1L, 2L, BotStrategyType.PANIC, new Signal("event:31",
                new OrderIntent(2L, OrderSide.BUY, 10_200L, 5L), 52_000_000L,
                null, null, BotOrderSignalStatus.PENDING, null), "{}", NOW);
    }
}
