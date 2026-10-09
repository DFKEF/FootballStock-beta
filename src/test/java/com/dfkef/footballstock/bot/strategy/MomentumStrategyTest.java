package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.domain.BotDecisionReason;

import com.dfkef.footballstock.bot.domain.BotOrderSignalStatus;

import static org.junit.jupiter.api.Assertions.*;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.bot.dto.BotDecisionData.SignalSnapshot;
import com.dfkef.footballstock.bot.dto.MomentumData.*;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** 실제 닫힌 봉·굴곡·체결 이탈로 판단하는 순수 모멘텀 전략 검증. */
class MomentumStrategyTest {
    private static final Instant START = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant END = START.plusSeconds(30 * 60);
    private static final List<Candle> BUY = candles(110, 100, 80, 100, 120, 140, 120, 110,
            100, 120, 140, 160, 140, 130, 145);
    private static final List<Candle> FRESH_BUY = candles(110, 100, 80, 100, 120, 140, 120, 110,
            100, 120, 140, 160, 140, 130, 120, 140, 160, 180, 160, 150);
    private static final List<Candle> SELL = BUY.stream()
            .map(c -> new Candle(c.bucketStart(), 240 - c.closePt())).toList();
    private final MomentumStrategy strategy = new MomentumStrategy();

    private static List<Candle> candles(long... closes) {
        List<Candle> rows = new ArrayList<>();
        for (int i = 0; i < closes.length; i++) {
            rows.add(new Candle(START.plusSeconds(i * 60L), closes[i]));
        }
        return rows;
    }

    private static TradePrice trade(long id, long price) {
        return new TradePrice(id, END.plusSeconds(id), price);
    }

    private static Input input(List<Candle> candles, State state, List<SignalSnapshot> signals,
                               List<TradePrice> trades, TradePrice latest, boolean allow) {
        return new Input(END.plusSeconds(100), START, END, CandleInterval.MIN_1, candles,
                trades, latest, state, signals, List.of(), allow);
    }

    private static BotContext context(Input input, long balance, long quantity, int fee) {
        return new BotContext(43L, 7L, 10200L, List.of(10000L, 10050L, 10100L, 10200L),
                99999L, null, balance, quantity, fee,
                new ObjectMapper().createObjectNode().put("lookbackTicks", 3)
                        .put("threshold", 0.01).put("size", 0.08),
                null, null, null, 7500, 6000, List.of(), input, null);
    }

    private Decision evaluate(Input input) {
        return strategy.evaluate(context(input, 10_000_000L, 100, 25));
    }

    private Decision firstBuy() {
        return evaluate(input(BUY, null, List.of(), List.of(), trade(1, 150), true));
    }

    private static SignalSnapshot placed(Decision decision, OrderStatus status) {
        Signal original = decision.signals().getFirst();
        Signal stored = new Signal(original.key(), original.intent(), original.budgetUnit(),
                original.momentumBasis(), null, BotOrderSignalStatus.PLACED, null);
        return new SignalSnapshot(1, stored, 99L, status, status == OrderStatus.FILLED ? 0 : 3);
    }

    @Test void buysFromFourConfirmedPivotsUsingActualTradeAndFeeBudget() {
        Decision decision = firstBuy();
        assertEquals(List.of(new OrderIntent(7, OrderSide.BUY, 154, 5)), decision.newOrders());
        assertEquals(100, decision.momentumState().boundaryPt());
        assertEquals(BotOrderSignalStatus.PENDING, decision.signals().getFirst().status());
        assertEquals(800_000, decision.signals().getFirst().budgetUnit());
        assertEquals(decision.newOrders().getFirst(), decision.signals().getFirst().intent());
        assertEquals(4, decision.momentumState().basis().pivots().size());
        assertNull(decision.panicState());
        assertTrue(decision.observations().isEmpty());
    }

    @Test void sellsFromFourDescendingPivots() {
        Decision decision = evaluate(input(SELL, null, List.of(), List.of(), trade(1, 90), true));
        assertEquals(List.of(new OrderIntent(7, OrderSide.SELL, 87, 8)), decision.newOrders());
        assertEquals(140, decision.momentumState().boundaryPt());
    }

    @Test void insufficientActualCandlesDoesNotUseTickHistory() {
        Decision decision = evaluate(input(BUY.subList(0, 8), null, List.of(), List.of(), trade(1, 150), true));
        assertTrue(decision.newOrders().isEmpty());
        assertEquals(BotDecisionReason.INSUFFICIENT_CANDLES, decision.momentumState().reason());
    }

    @Test void distinguishesInsufficientPivotsFromNoDirection() {
        Decision insufficient = evaluate(input(candles(1,2,3,4,5,6,7,8,9), null, List.of(), List.of(), trade(1, 150), true));
        assertEquals(BotDecisionReason.INSUFFICIENT_PIVOTS, insufficient.momentumState().reason());
        List<Candle> noDirection = new ArrayList<>(BUY);
        noDirection.set(8, new Candle(BUY.get(8).bucketStart(), 70));
        assertEquals(BotDecisionReason.NO_DIRECTION, evaluate(input(noDirection, null, List.of(), List.of(), trade(1, 150), true)).momentumState().reason());
    }

    @Test void filtersOutsideWindowAndOngoingRowsWithoutWidening() {
        List<Candle> rows = new ArrayList<>(BUY.subList(0, 8));
        rows.add(new Candle(START.minusSeconds(60), 60));
        rows.add(new Candle(END, 200));
        rows.add(new Candle(END.minusSeconds(30), 180));
        assertEquals(BotDecisionReason.INSUFFICIENT_CANDLES, evaluate(input(rows, null, List.of(), List.of(), trade(1, 150), true)).momentumState().reason());
    }

    @Test void noActualTradeCannotEnter() {
        Decision decision = evaluate(input(BUY, null, List.of(), List.of(), null, true));
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void currentPriceOutsideBoundaryCannotEnterButEqualityCan() {
        assertTrue(evaluate(input(BUY, null, List.of(), List.of(), trade(1, 99), true)).newOrders().isEmpty());
        assertFalse(evaluate(input(BUY, null, List.of(), List.of(), trade(1, 100), true)).newOrders().isEmpty());
        assertTrue(evaluate(input(SELL, null, List.of(), List.of(), trade(1, 141), true)).newOrders().isEmpty());
    }

    @Test void crossingThenRecoveryCancelsOnlyActiveRemainderAndRecordsFirstCrossing() {
        Decision first = firstBuy();
        TradePrice crossing = trade(2, 99);
        Decision decision = evaluate(input(BUY, first.momentumState(), List.of(placed(first, OrderStatus.PARTIALLY_FILLED)),
                List.of(trade(3, 150), crossing), trade(3, 150), true));
        assertEquals(List.of(99L), decision.cancelOrderIds());
        assertEquals(crossing.executedAt(), decision.momentumState().invalidatedAt());
        assertEquals(3L, decision.momentumState().lastCheckedTradeId());
        assertTrue(decision.newOrders().isEmpty());
        assertEquals(BotOrderSignalStatus.INVALIDATED, decision.signals().getFirst().status());
    }

    @Test void boundaryEqualityAndAlreadyCheckedTradesPreserveOrder() {
        Decision first = firstBuy();
        Decision decision = evaluate(input(BUY, first.momentumState(), List.of(placed(first, OrderStatus.NEW)),
                List.of(trade(1, 1), trade(2, 100)), trade(2, 100), true));
        assertTrue(decision.cancelOrderIds().isEmpty());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void pendingSameStructureAndFilledSameStructureDoNotRepeat() {
        Decision first = firstBuy();
        SignalSnapshot pending = new SignalSnapshot(1, first.signals().getFirst(), null, null, 0);
        assertTrue(evaluate(input(BUY, first.momentumState(), List.of(pending), List.of(), trade(1, 150), true)).newOrders().isEmpty());
        assertTrue(evaluate(input(BUY, first.momentumState(), List.of(placed(first, OrderStatus.FILLED)), List.of(), trade(1, 150), true)).newOrders().isEmpty());
    }

    @Test void freshSameDirectionTightensBoundaryAndConsumesWithoutQueue() {
        Decision first = firstBuy();
        Decision tightened = evaluate(input(FRESH_BUY, first.momentumState(), List.of(placed(first, OrderStatus.NEW)), List.of(), trade(2, 170), true));
        assertEquals(120, tightened.momentumState().boundaryPt());
        assertEquals(2L, tightened.momentumState().boundaryAppliedTradeId());
        assertTrue(tightened.newOrders().isEmpty());
        assertNotEquals(first.momentumState().lastSignalKey(), tightened.momentumState().lastSignalKey());
        assertEquals(BotOrderSignalStatus.SKIPPED, tightened.signals().getFirst().status());
        assertTrue(evaluate(input(FRESH_BUY, tightened.momentumState(), List.of(placed(first, OrderStatus.FILLED)), List.of(), trade(3, 170), true)).newOrders().isEmpty());
    }

    @Test void tightenedBoundaryOnlyChecksLaterTrades() {
        Decision first = firstBuy();
        Decision tightened = evaluate(input(FRESH_BUY, first.momentumState(), List.of(placed(first, OrderStatus.NEW)),
                List.of(trade(2, 110), trade(3, 170)), trade(3, 170), true));
        assertTrue(tightened.cancelOrderIds().isEmpty());
        Decision crossing = evaluate(input(FRESH_BUY, tightened.momentumState(), List.of(placed(first, OrderStatus.NEW)),
                List.of(trade(2, 110), trade(4, 119)), trade(4, 119), true));
        assertEquals(List.of(99L), crossing.cancelOrderIds());
    }

    @Test void freshStructureAfterFillCanEnterOnce() {
        Decision first = firstBuy();
        Decision decision = evaluate(input(FRESH_BUY, first.momentumState(), List.of(placed(first, OrderStatus.FILLED)), List.of(), trade(2, 170), true));
        assertEquals(1, decision.newOrders().size());
    }

    @Test void oppositeStructureCancelsBeforeNewOrder() {
        Decision first = firstBuy();
        List<Candle> freshSell = SELL.stream().map(c -> new Candle(c.bucketStart().plusSeconds(60), c.closePt())).toList();
        Decision decision = evaluate(input(freshSell, first.momentumState(), List.of(placed(first, OrderStatus.NEW)), List.of(), trade(2, 110), true));
        assertEquals(List.of(99L), decision.cancelOrderIds());
        assertEquals(OrderSide.SELL, decision.newOrders().getFirst().side());
    }

    @Test void lowNonParticipatingTickStillCancelsButDoesNotCreatePending() {
        Decision first = firstBuy();
        Decision decision = evaluate(input(BUY, first.momentumState(), List.of(placed(first, OrderStatus.NEW)), List.of(trade(2, 99)), trade(2, 99), false));
        assertEquals(List.of(99L), decision.cancelOrderIds());
        assertTrue(decision.newOrders().isEmpty());
        assertTrue(evaluate(input(BUY, null, List.of(), List.of(), trade(1, 150), false)).signals().isEmpty());
    }

    @Test void skippedZeroAssetsConsumesOpportunity() {
        Input initial = input(BUY, null, List.of(), List.of(), trade(1, 150), true);
        Decision skipped = strategy.evaluate(context(initial, 0, 0, 25));
        assertEquals(BotOrderSignalStatus.SKIPPED, skipped.signals().getFirst().status());
        assertNull(skipped.signals().getFirst().intent());
        assertNotNull(skipped.momentumState().lastSignalKey());
        assertTrue(evaluate(input(BUY, skipped.momentumState(), List.of(), List.of(), trade(2, 150), true)).newOrders().isEmpty());
    }

    @Test void correctionAloneCannotCreateNewOpportunity() {
        Decision first = firstBuy();
        List<Candle> corrected = new ArrayList<>(BUY);
        corrected.set(11, new Candle(BUY.get(11).bucketStart(), 170));
        Decision decision = evaluate(input(corrected, first.momentumState(), List.of(placed(first, OrderStatus.FILLED)), List.of(), trade(2, 150), true));
        assertTrue(decision.newOrders().isEmpty());
        assertEquals(first.momentumState().lastSignalKey(), decision.momentumState().lastSignalKey());
    }

    @Test void retainedOriginalRangeCanInvalidateCorrectedBasisAfterCachePurge() {
        Decision first = firstBuy();
        List<Candle> corrected = new ArrayList<>(BUY);
        corrected.set(8, new Candle(BUY.get(8).bucketStart(), 70));
        Input input = new Input(END.plusSeconds(100), START, END, CandleInterval.MIN_1, List.of(), List.of(),
                trade(2, 150), first.momentumState(), List.of(placed(first, OrderStatus.NEW)), corrected, false);
        Decision decision = evaluate(input);
        assertEquals(List.of(99L), decision.cancelOrderIds());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void missingCachedRowsAloneDoesNotInvalidate() {
        Decision first = firstBuy();
        Decision decision = evaluate(input(BUY.subList(9, 15), first.momentumState(), List.of(placed(first, OrderStatus.NEW)), List.of(), trade(2, 150), true));
        assertTrue(decision.cancelOrderIds().isEmpty());
        assertEquals(OrderSide.BUY, decision.momentumState().direction());
    }

    @Test void invalidatedStructureNeedsPivotAfterInvalidation() {
        Decision first = firstBuy();
        State invalid = new State(null, 0, null, null, 2L, START.plusSeconds(14 * 60),
                first.momentumState().lastSignalKey(), null, BotDecisionReason.BOUNDARY_CROSSED);
        assertTrue(evaluate(input(BUY, invalid, List.of(), List.of(), trade(3, 170), true)).newOrders().isEmpty());
        assertEquals(1, evaluate(input(FRESH_BUY, invalid, List.of(), List.of(), trade(3, 170), true)).newOrders().size());
    }

    @Test void feeCeilingKeepsBuyWithinExactBudget() {
        Decision decision = strategy.evaluate(context(input(BUY, null, List.of(), List.of(), trade(1, 150), true), 1_930_000, 0, 25));
        long budget = decision.signals().getFirst().budgetUnit();
        assertEquals(154_400, budget);
        long cost = Money.ptToUnit(154) * decision.newOrders().getFirst().quantity();
        assertTrue(cost + Money.feeCeilUnit(cost, 25) <= budget);
        assertTrue(cost + Money.ptToUnit(154) + Money.feeCeilUnit(cost + Money.ptToUnit(154), 25) > budget);
    }

    @Test void missingPureInputNeverFallsBackToTickPrices() {
        assertThrows(NullPointerException.class, () -> evaluate(null));
    }

    @Test void exactPriceOverflowPropagates() {
        assertThrows(ArithmeticException.class, () -> evaluate(input(BUY, null, List.of(), List.of(), trade(1, Long.MAX_VALUE), true)));
    }

    @Test void consecutiveHighCandidatesKeepMoreExtremeAndEarlierTie() {
        List<Candle> extreme = candles(110,100,80,100,120,140,120,110,110,130,150,130,120,110,100,120,130,170,150,140);
        Decision decision = evaluate(input(extreme, null, List.of(), List.of(), trade(1, 150), true));
        assertEquals(START.plusSeconds(10 * 60), decision.momentumState().basis().pivots().get(1).bucketStart());
        List<Candle> tie = new ArrayList<>(extreme);
        tie.set(10, new Candle(extreme.get(10).bucketStart(), 140));
        Decision tied = evaluate(input(tie, null, List.of(), List.of(), trade(1, 150), true));
        assertEquals(START.plusSeconds(5 * 60), tied.momentumState().basis().pivots().get(1).bucketStart());
    }

    @Test void equalityWithNeighborPreventsCandidatePivot() {
        List<Candle> plateau = new ArrayList<>(BUY);
        plateau.set(3, new Candle(BUY.get(3).bucketStart(), 80));
        assertEquals(BotDecisionReason.INSUFFICIENT_PIVOTS, evaluate(input(plateau, null, List.of(), List.of(), trade(1, 150), true)).momentumState().reason());
    }

    @Test void sparseActualCandlesRemainActualNeighborsWithoutGapFill() {
        List<Candle> sparse = BUY.stream().map(c -> new Candle(START.plusSeconds(
                java.time.Duration.between(START, c.bucketStart()).getSeconds() * 2), c.closePt())).toList();
        Decision decision = evaluate(input(sparse, null, List.of(), List.of(), trade(1, 150), true));
        assertEquals(1, decision.newOrders().size());
        assertEquals(START.plusSeconds(22 * 60), decision.momentumState().basis().pivots().getLast().bucketStart());
    }

    @Test void pendingInvalidationUpdatesSignalWithoutInventingOrderId() {
        Decision first = firstBuy();
        SignalSnapshot pending = new SignalSnapshot(1, first.signals().getFirst(), null, null, 0);
        Decision decision = evaluate(input(BUY, first.momentumState(), List.of(pending), List.of(trade(2, 99)), trade(2, 99), false));
        assertEquals(BotOrderSignalStatus.INVALIDATED, decision.signals().getFirst().status());
        assertEquals(first.signals().getFirst().key(), decision.signals().getFirst().key());
        assertTrue(decision.cancelOrderIds().isEmpty());
    }

    @Test void originalSignalCorrectionStillCancelsAfterBoundaryWasTightened() {
        Decision first = firstBuy();
        SignalSnapshot order = placed(first, OrderStatus.NEW);
        Decision tightened = evaluate(input(FRESH_BUY, first.momentumState(), List.of(order), List.of(), trade(2, 170), true));
        List<Candle> corrected = new ArrayList<>(FRESH_BUY);
        corrected.set(2, new Candle(FRESH_BUY.get(2).bucketStart(), 150));
        Input input = new Input(END.plusSeconds(100), START, END, CandleInterval.MIN_1, FRESH_BUY, List.of(),
                trade(3, 170), tightened.momentumState(), List.of(order), corrected, false);
        assertEquals(List.of(99L), evaluate(input).cancelOrderIds());
    }

    @Test void correctionCreatingEarlierPivotCannotCreateFreshOrderAfterFill() {
        Decision first = firstBuy();
        List<Candle> corrected = new ArrayList<>(BUY);
        corrected.set(10, new Candle(BUY.get(10).bucketStart(), 170));
        corrected.set(11, new Candle(BUY.get(11).bucketStart(), 140));
        corrected.set(12, new Candle(BUY.get(12).bucketStart(), 135));
        Decision decision = evaluate(input(corrected, first.momentumState(), List.of(placed(first, OrderStatus.FILLED)), List.of(), trade(2, 150), true));
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void sameDirectionActiveBoundaryNeverRelaxes() {
        Decision first = evaluate(input(FRESH_BUY, null, List.of(), List.of(), trade(1, 170), true));
        List<Candle> weaker = new ArrayList<>(FRESH_BUY.stream()
                .map(c -> new Candle(c.bucketStart().plusSeconds(60), c.closePt())).toList());
        weaker.set(8, new Candle(weaker.get(8).bucketStart(), 90));
        weaker.set(14, new Candle(weaker.get(14).bucketStart(), 100));
        Decision decision = evaluate(input(weaker, first.momentumState(), List.of(placed(first, OrderStatus.NEW)), List.of(), trade(2, 170), true));
        assertEquals(120, decision.momentumState().boundaryPt());
        assertTrue(decision.newOrders().isEmpty());
        assertEquals(BotOrderSignalStatus.SKIPPED, decision.signals().getFirst().status());
    }

    @Test void shortMediumLongUseSuppliedActualIntervalAndExactWindow() {
        for (CandleInterval interval : List.of(CandleInterval.MIN_1, CandleInterval.MIN_15, CandleInterval.HOUR_1)) {
            List<Candle> rows = BUY.stream().map(c -> new Candle(START.plusSeconds(
                    java.time.Duration.between(START, c.bucketStart()).toMinutes() * interval.length().toSeconds()), c.closePt())).toList();
            Instant end = START.plusSeconds(interval == CandleInterval.MIN_1 ? 15 * 60L
                    : interval == CandleInterval.MIN_15 ? 24 * 60 * 60L : 7 * 24 * 60 * 60L);
            Input input = new Input(end, START, end, interval, rows, List.of(), new TradePrice(1, end, 150), null, List.of(), List.of(), true);
            Decision decision = evaluate(input);
            assertEquals(1, decision.newOrders().size());
            assertEquals(end, decision.momentumState().basis().windowEnd());
            assertEquals(interval, decision.momentumState().basis().interval());
        }
    }

    @Test void sellCrossingThenRecoveryKeepsFilledSharesAndCancelsRemainder() {
        Decision first = evaluate(input(SELL, null, List.of(), List.of(), trade(1, 90), true));
        Decision decision = evaluate(input(SELL, first.momentumState(), List.of(placed(first, OrderStatus.PARTIALLY_FILLED)),
                List.of(trade(2, 140), trade(3, 141), trade(4, 90)), trade(4, 90), true));
        assertEquals(List.of(99L), decision.cancelOrderIds());
        assertEquals(trade(3, 141).executedAt(), decision.momentumState().invalidatedAt());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void freshSellBoundaryTightensDownAndDoesNotRetroactivelyCross() {
        Decision first = evaluate(input(SELL, null, List.of(), List.of(), trade(1, 90), true));
        List<Candle> freshSell = FRESH_BUY.stream().map(c -> new Candle(c.bucketStart(), 240 - c.closePt())).toList();
        Decision tightened = evaluate(input(freshSell, first.momentumState(), List.of(placed(first, OrderStatus.NEW)),
                List.of(trade(2, 130), trade(3, 70)), trade(3, 70), true));
        assertEquals(120, tightened.momentumState().boundaryPt());
        assertTrue(tightened.cancelOrderIds().isEmpty());
        assertTrue(tightened.newOrders().isEmpty());
        assertEquals(List.of(99L), evaluate(input(freshSell, tightened.momentumState(), List.of(placed(first, OrderStatus.NEW)),
                List.of(trade(4, 121)), trade(4, 121), false)).cancelOrderIds());
    }

    @Test void tooLittleFeeBudgetAndZeroSellInventoryAreConsumedWithoutIntent() {
        Decision skippedBuy = strategy.evaluate(context(input(BUY, null, List.of(), List.of(), trade(1, 150), true), 1_929_800, 100, 25));
        assertTrue(skippedBuy.newOrders().isEmpty());
        assertEquals(BotOrderSignalStatus.SKIPPED, skippedBuy.signals().getFirst().status());
        Decision skippedSell = strategy.evaluate(context(input(SELL, null, List.of(), List.of(), trade(1, 90), true), 10_000_000, 0, 25));
        assertTrue(skippedSell.newOrders().isEmpty());
        assertEquals(BotOrderSignalStatus.SKIPPED, skippedSell.signals().getFirst().status());
    }
}
