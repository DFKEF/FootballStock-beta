package com.dfkef.footballstock.bot.strategy;

import static org.junit.jupiter.api.Assertions.*;

import com.dfkef.footballstock.bot.dto.BotOrderPriceData.PriceSelection;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.repository.OrderRepository.OrderBookLevel;
import java.util.List;
import org.junit.jupiter.api.Test;

class BotOrderPriceCalculatorTest {
    private final BotOrderPriceCalculator calculator = new BotOrderPriceCalculator();

    @Test
    void selectsLastRequiredAskFromSortedActualDepth() {
        PriceSelection result = calculator.selectPrice(OrderSide.BUY, 4050, 3900, 4200, 10,
                List.of(level("SELL", 4040, 10), level("SELL", 4000, 4), level("SELL", 4020, 3)));
        assertEquals(4050, result.originalLimitPt());
        assertEquals(4050, result.effectiveLimitPt());
        assertEquals(10, result.targetQuantity());
        assertEquals(17, result.observedQuantity());
        assertEquals(4040L, result.lastRequiredPricePt());
        assertTrue(result.sufficient());
        assertEquals(4040, result.selectedPricePt());
    }

    @Test
    void excludesOutOfLimitAndSameSideDepthWhenInsufficient() {
        PriceSelection result = calculator.selectPrice(OrderSide.BUY, 4050, 3900, 4200, 10,
                List.of(level("SELL", 4000, 4), level("SELL", 4020, 3),
                        level("SELL", 4100, 10), level("BUY", 4010, 100)));
        assertEquals(7, result.observedQuantity());
        assertFalse(result.sufficient());
        assertNull(result.lastRequiredPricePt());
        assertEquals(4050, result.selectedPricePt());
    }

    @Test
    void selectsLastRequiredBidOrFloorWhenInsufficient() {
        PriceSelection enough = calculator.selectPrice(OrderSide.SELL, 4000, 3900, 4200, 10,
                List.of(level("BUY", 4010, 10), level("BUY", 4050, 4), level("BUY", 4030, 3)));
        assertTrue(enough.sufficient());
        assertEquals(4010, enough.selectedPricePt());
        PriceSelection shortDepth = calculator.selectPrice(OrderSide.SELL, 4000, 3900, 4200, 10,
                List.of(level("BUY", 3990, 10), level("BUY", 4050, 4), level("BUY", 4030, 3)));
        assertEquals(7, shortDepth.observedQuantity());
        assertEquals(4000, shortDepth.selectedPricePt());
        assertFalse(shortDepth.sufficient());
    }

    @Test
    void includesExactLimitAndExactQuantity() {
        for (OrderSide side : OrderSide.values()) {
            PriceSelection result = calculator.selectPrice(side, 4000, 3900, 4200, 10,
                    List.of(level(side == OrderSide.BUY ? "SELL" : "BUY", 4000, 10)));
            assertTrue(result.sufficient());
            assertEquals(10, result.observedQuantity());
            assertEquals(4000, result.selectedPricePt());
        }
    }

    @Test
    void emptyBookUsesEffectiveLimitAndClipsRestingPricesToAdmissionBand() {
        assertEquals(4200, calculator.selectPrice(OrderSide.BUY, 4500, 3900, 4200, 10, List.of()).selectedPricePt());
        assertEquals(3900, calculator.selectPrice(OrderSide.SELL, 3800, 3900, 4200, 10, List.of()).selectedPricePt());
        assertEquals(3900, calculator.selectPrice(OrderSide.BUY, 4050, 3900, 4200, 10,
                List.of(level("SELL", 3800, 10))).selectedPricePt());
        assertEquals(4200, calculator.selectPrice(OrderSide.SELL, 4000, 3900, 4200, 10,
                List.of(level("BUY", 4300, 10))).selectedPricePt());
    }

    @Test
    void rejectsInvalidRangesAndNonpositiveQuantity() {
        assertEquals(1, calculator.effectiveLimitPt(OrderSide.SELL, 0, 1, 100));
        assertThrows(IllegalArgumentException.class, () -> calculator.effectiveLimitPt(OrderSide.BUY, 9, 10, 20));
        assertThrows(IllegalArgumentException.class, () -> calculator.effectiveLimitPt(OrderSide.SELL, 21, 10, 20));
        assertThrows(IllegalArgumentException.class, () -> calculator.effectiveLimitPt(OrderSide.BUY, 10, 20, 10));
        assertThrows(IllegalArgumentException.class, () -> calculator.effectiveLimitPt(OrderSide.SELL, 10, 0, 20));
        assertThrows(IllegalArgumentException.class, () -> calculator.selectPrice(OrderSide.BUY, 10, 1, 20, 0, List.of()));
        assertThrows(IllegalArgumentException.class, () -> calculator.selectPrice(OrderSide.SELL, 10, 1, 20, -1, List.of()));
    }

    @Test
    void accumulatesAllDepthWithoutTopNCutoffAndFailsOnOverflow() {
        List<OrderBookLevel> levels = java.util.stream.LongStream.rangeClosed(1, 30)
                .mapToObj(price -> level("SELL", price, 1)).toList();
        assertEquals(30, calculator.selectPrice(OrderSide.BUY, 100, 1, 100, 30, levels).selectedPricePt());
        assertThrows(ArithmeticException.class, () -> calculator.selectPrice(OrderSide.BUY, 100, 1, 100,
                Long.MAX_VALUE, List.of(level("SELL", 10, Long.MAX_VALUE - 1), level("SELL", 20, 2))));
    }

    private OrderBookLevel level(String side, long price, long quantity) {
        return new OrderBookLevel() {
            public String getSide() { return side; }
            public long getPrice() { return price; }
            public long getQuantity() { return quantity; }
        };
    }
}
