package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.domain.BotObservationType;

import com.dfkef.footballstock.bot.domain.BotDecisionReason;

import com.dfkef.footballstock.bot.domain.BotOrderSignalStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Observation;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.bot.dto.BotDecisionData.SignalSnapshot;
import com.dfkef.footballstock.bot.dto.PanicData;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import java.util.List;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.exc.JsonNodeException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** {@link PanicStrategy}의 이벤트 판정과 라이브 평점 밸브를 검증한다 (BOT-DESIGN §2.3). */
class PanicStrategyTest {

    private static final long BOT_MEMBER_ID = 44L;
    private static final long OTHER_BOT_MEMBER_ID = 45L;
    private static final long PLAYER_ID = 7L;
    private static final long ASSIGNED_EXTERNAL_PLAYER_ID = 276L;
    private static final long OTHER_EXTERNAL_PLAYER_ID = 777L;
    private static final long PLAYER_TEAM_ID = 50L;
    private static final long OPPONENT_TEAM_ID = 51L;
    private static final long REFERENCE_PRICE_PT = 10_000L;
    private static final long AVAILABLE_BALANCE_UNIT = 408_000_000L;
    private static final long RATING_BALANCE_UNIT = 1_020_000_000L;
    private static final long AVAILABLE_QUANTITY = 40L;
    private static final int INITIAL_BUY_RATING_UPPER_BOUND_MILLI = 7_500;
    private static final int INITIAL_SELL_RATING_LOWER_BOUND_MILLI = 6_000;
    private static final JsonNode PARAMS = new ObjectMapper().readTree("""
            {"dumpRate":0.05,"dumpPortion":0.5,"buyPortion":0.05}
            """);

    private final PanicStrategy strategy = new PanicStrategy();

    @ParameterizedTest
    @EnumSource(
            value = EventType.class,
            names = {"YELLOW_CARD", "TRANSFER_RUMOR", "TRANSFER_CONFIRMED", "SUB_IN", "SUB_OUT", "VAR"}
    )
    @DisplayName("방향이 불명확하거나 일상적인 이벤트에는 주문하지 않는다")
    void nonTradingEventCreatesNoIntent(EventType eventType) {
        BotContext ctx = contextWith(List.of(eventOf(eventType)));

        assertTrue(strategy.evaluate(ctx).newOrders().isEmpty());
    }

    @Test
    @DisplayName("INJURY가 보이면 현재가보다 5% 낮게 보유량의 50%를 매도한다")
    void injuryCreatesPanicSellIntent() {
        BotContext ctx = contextWith(List.of(eventOf(EventType.INJURY)));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, names = {"RED_CARD", "SUSPENSION"})
    @DisplayName("담당 선수의 RED_CARD·SUSPENSION도 투매한다")
    void assignedPlayerOtherBadEventCreatesPanicSellIntent(EventType eventType) {
        BotContext ctx = contextWith(List.of(eventOf(eventType)));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, names = {"GOAL", "ASSIST", "RETURN"})
    @DisplayName("GOAL·ASSIST·RETURN이 보이면 현재가보다 2% 높게 가용 현금의 5%만큼 매수한다")
    void goodEventCreatesReliefBuyIntent(EventType eventType) {
        BotContext ctx = contextWith(List.of(eventOf(eventType)));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @Test
    @DisplayName("상대 팀 선수의 GOAL은 담당 선수에게 악재다")
    void opponentGoalCreatesPanicSellIntent() {
        BotVisibleEvent opponentGoal = eventOf(
                EventType.GOAL, OTHER_EXTERNAL_PLAYER_ID, OPPONENT_TEAM_ID, null, null);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(contextWith(List.of(opponentGoal))).newOrders()
        );
    }

    @Test
    @DisplayName("동료의 GOAL은 담당 선수에게 중립이다")
    void teammateGoalCreatesNoIntent() {
        BotVisibleEvent teammateGoal = eventOf(
                EventType.GOAL, OTHER_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID, null, null);

        assertTrue(strategy.evaluate(contextWith(List.of(teammateGoal))).newOrders().isEmpty());
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, mode = EnumSource.Mode.EXCLUDE, names = "GOAL")
    @DisplayName("타인의 GOAL 이외 이벤트는 모두 중립이다")
    void otherPlayersNonGoalEventCreatesNoIntent(EventType eventType) {
        BotVisibleEvent event = eventOf(
                eventType, OTHER_EXTERNAL_PLAYER_ID, OPPONENT_TEAM_ID, null, null);

        assertTrue(strategy.evaluate(contextWith(List.of(event))).newOrders().isEmpty());
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, names = {"GOAL", "ASSIST"})
    @DisplayName("담당 선수의 GOAL·ASSIST 취소는 악재다")
    void assignedPlayerScoringCancellationCreatesPanicSellIntent(EventType supersededType) {
        BotVisibleEvent cancellation = eventOf(
                EventType.VAR_CANCEL, ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID,
                supersededType, ASSIGNED_EXTERNAL_PLAYER_ID);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(contextWith(List.of(cancellation))).newOrders()
        );
    }

    @Test
    @DisplayName("담당 선수의 퇴장 취소는 투매하지 않는다")
    void assignedPlayerRedCardCancellationCreatesNoIntent() {
        BotVisibleEvent cancellation = eventOf(
                EventType.VAR_CANCEL, ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID,
                EventType.RED_CARD, ASSIGNED_EXTERNAL_PLAYER_ID);

        assertTrue(strategy.evaluate(contextWith(List.of(cancellation))).newOrders().isEmpty());
    }

    @Test
    @DisplayName("원본 득점 선수가 담당 선수여도 취소 행 선수가 타인이면 중립이다")
    void otherPlayersCancellationOfAssignedPlayersGoalCreatesNoIntent() {
        BotVisibleEvent cancellation = eventOf(
                EventType.VAR_CANCEL, OTHER_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID,
                EventType.GOAL, ASSIGNED_EXTERNAL_PLAYER_ID);

        assertTrue(strategy.evaluate(contextWith(List.of(cancellation))).newOrders().isEmpty());
    }

    @Test
    @DisplayName("득점자 변경은 옛 득점자에게 악재다")
    void scoringPlayerChangeCreatesPanicSellIntentForOldScorer() {
        BotVisibleEvent scoringPlayerChange = eventOf(
                EventType.GOAL, OTHER_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID,
                EventType.GOAL, ASSIGNED_EXTERNAL_PLAYER_ID);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(contextWith(List.of(scoringPlayerChange))).newOrders()
        );
    }

    @Test
    @DisplayName("같은 방향 호재가 2건이면 buyPortion을 2배로 곱한다")
    void twoGoodEventsInSameDirectionDoubleBuyPortion() {
        BotContext ctx = contextWith(List.of(
                eventOf(1L, EventType.GOAL),
                eventOf(2L, EventType.GOAL)
        ));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 4L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @Test
    @DisplayName("같은 방향 악재가 2건이면 dumpPortion을 2배로 곱한다")
    void twoBadEventsInSameDirectionDoubleDumpPortion() {
        BotContext ctx = contextWith(List.of(
                eventOf(1L, EventType.INJURY),
                eventOf(2L, EventType.INJURY)
        ));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 40L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @Test
    @DisplayName("같은 방향 이벤트가 3건이어도 배수는 2에서 멈춘다")
    void threeSameDirectionEventsStopMultiplierAtTwo() {
        BotContext ctx = contextWith(List.of(
                eventOf(1L, EventType.GOAL),
                eventOf(2L, EventType.GOAL),
                eventOf(3L, EventType.GOAL)
        ));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 4L)),
                strategy.evaluate(ctx).newOrders()
        );
    }

    @Test
    @DisplayName("6.8을 본 뒤 7.5가 되면 기준가보다 2% 높게 매수한다")
    void ratingSevenPointFiveAfterSixPointEightCreatesBuy() {
        List<OrderIntent> intentList = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_500, 100L, 6_800, 6_800)).newOrders();

        assertEquals(OrderSide.BUY, intentList.getFirst().side());
        assertEquals(10_200L, intentList.getFirst().price());
    }

    @Test
    @DisplayName("6.8을 본 뒤 8.0이면 7.5일 때보다 많이 매수한다")
    void ratingEightCreatesMoreBuyThanSevenPointFive() {
        long atSevenPointFive = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_500, 100L, 6_800, 6_800)).newOrders().getFirst().quantity();
        long atEight = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 8_000, 100L, 6_800, 6_800)).newOrders().getFirst().quantity();

        assertTrue(atEight > atSevenPointFive);
    }

    @Test
    @DisplayName("6.8을 본 뒤 6.2가 되면 기준가보다 2% 낮게 매도한다")
    void ratingSixPointTwoAfterSixPointEightCreatesSell() {
        List<OrderIntent> intentList = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_200, 100L, 6_800, 6_800)).newOrders();

        assertEquals(OrderSide.SELL, intentList.getFirst().side());
        assertEquals(9_800L, intentList.getFirst().price());
    }

    @Test
    @DisplayName("6.8을 본 뒤 5.5면 6.2일 때보다 많이 매도한다")
    void ratingFivePointFiveCreatesMoreSellThanSixPointTwo() {
        long atSixPointTwo = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_200, 100L, 6_800, 6_800)).newOrders().getFirst().quantity();
        long atFivePointFive = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 5_500, 100L, 6_800, 6_800)).newOrders().getFirst().quantity();

        assertTrue(atFivePointFive > atSixPointTwo);
    }

    @ParameterizedTest
    @ValueSource(ints = {6_500, 6_800, 6_999})
    @DisplayName("6.8을 본 뒤 1인분 구간 안에서는 주문하지 않는다")
    void ratingInNeutralRangeCreatesNoIntent(int ratingMilli) {
        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, ratingMilli, 100L, 6_800, 6_800)).newOrders().isEmpty());
    }

    @Test
    @DisplayName("공포봇 설정에 dumpRate가 없으면 대체값으로 매도하지 않고 멈춘다")
    void missingDumpRateFailsInsteadOfUsingFallback() {
        JsonNode missingDumpRate = new ObjectMapper().readTree(
                "{\"dumpPortion\":0.30,\"buyPortion\":0.05}");

        assertThrows(JsonNodeException.class, () -> strategy.evaluate(
                contextWithParams(List.of(eventOf(EventType.INJURY)), missingDumpRate)).newOrders());
    }

    @ParameterizedTest(name = "평점 {0} → {1}")
    @CsvSource({
            "6499, SELL",
            "6500, NONE",
            "6999, NONE",
            "7000, BUY"
    })
    @DisplayName("평점 경계는 6.5 미만 bad, 6.5 이상 7.0 미만 중립, 7.0 이상 good이다")
    void ratingBoundariesProduceRequiredDirection(int ratingMilli, String expectedDirection) {
        List<OrderIntent> intents = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, ratingMilli, 100L, 6_500, 6_500)).newOrders();

        if ("NONE".equals(expectedDirection)) {
            assertTrue(intents.isEmpty());
            return;
        }
        assertEquals(OrderSide.valueOf(expectedDirection), intents.getFirst().side());
    }

    @Test
    @DisplayName("평점 6.8→7.8→6.8→6.0은 관망→매수→관망→매도 판단을 만든다")
    void reactsToRatingRiseReturnAndFall() {
        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_800, 100L, 6_800, 6_800)).newOrders().isEmpty());

        List<OrderIntent> buyIntents = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_800, 100L, 6_800, 6_800)).newOrders();
        assertEquals(OrderSide.BUY, buyIntents.getFirst().side());

        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_800, 100L, 7_800, 6_800)).newOrders().isEmpty());

        List<OrderIntent> sellIntents = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_000, 100L, 7_800, 6_800)).newOrders();
        assertEquals(OrderSide.SELL, sellIntents.getFirst().side());
    }

    @Test
    @DisplayName("평점이 없으면 밸브와 워터마크를 멈춘다")
    void nullRatingStopsValveAndWatermark() {
        assertTrue(strategy.evaluate(ratingContext(BOT_MEMBER_ID, null, 100L)).newOrders().isEmpty());

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)),
                strategy.evaluate(ratingContext(BOT_MEMBER_ID, 7_600, 100L)).newOrders()
        );
    }

    @Test
    @DisplayName("매도 계단을 계산해도 수량이 0주면 조용히 생략한다")
    void zeroQuantitySellStepIsSkipped() {
        assertTrue(strategy.evaluate(ratingContext(BOT_MEMBER_ID, 5_900, 49L)).newOrders().isEmpty());
    }

    @Test
    @DisplayName("평점이 워터마크 아래로 내려갔다가 오르면 새로 높아진 계단만 추가한다")
    void buyWatermarkOnlyAddsNewSteps() {
        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 6L)),
                strategy.evaluate(ratingContext(BOT_MEMBER_ID, 7_800, 100L)).newOrders()
        );
        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_500, 100L, 7_800, 6_000)).newOrders().isEmpty());
        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)),
                strategy.evaluate(ratingContext(
                        BOT_MEMBER_ID, 7_900, 100L, 7_800, 6_000)).newOrders()
        );
    }

    @Test
    @DisplayName("평점 워터마크는 봇마다 독립적이다")
    void ratingWatermarkIsIndependentPerBot() {
        List<OrderIntent> expected = List.of(
                new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 6L));

        assertEquals(expected, strategy.evaluate(ratingContext(BOT_MEMBER_ID, 7_800, 100L)).newOrders());
        assertEquals(expected, strategy.evaluate(ratingContext(OTHER_BOT_MEMBER_ID, 7_800, 100L)).newOrders());
    }

    @Test
    @DisplayName("같은 틱의 안도 매수와 평점 매수는 이벤트부터 남은 현금 안에서 주문한다")
    void sameDirectionEventPrecedesValveWithinRemainingBalance() {
        BotContext sameTick = context(
                BOT_MEMBER_ID,
                RATING_BALANCE_UNIT,
                100L,
                8_000,
                List.of(assignedPlayerEvent(EventType.GOAL))
        );

        assertEquals(
                List.of(
                        new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 5L),
                        new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 9L)
                ),
                strategy.evaluate(sameTick).newOrders()
        );
    }

    @Test
    @DisplayName("같은 틱의 악재 매도와 평점 매도는 이벤트부터 남은 보유량 안에서 주문한다")
    void sameDirectionSellEventPrecedesValveWithinRemainingQuantity() {
        BotContext sameTick = context(
                BOT_MEMBER_ID,
                RATING_BALANCE_UNIT,
                100L,
                5_500,
                List.of(assignedPlayerEvent(EventType.INJURY))
        );

        assertEquals(
                List.of(
                        new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 50L),
                        new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_800L, 5L)
                ),
                strategy.evaluate(sameTick).newOrders()
        );
    }

    private static final Instant PANIC_NOW = Instant.parse("2026-10-01T05:00:00Z");

    private static PanicData.State savedState(int rating, int buyWatermark, int sellWatermark) {
        return new PanicData.State(10L, true, rating, buyWatermark, sellWatermark, PLAYER_TEAM_ID);
    }

    private static PanicData.Input persistentInput(String ratingKey, PanicData.State state,
                                                   List<SignalSnapshot> signals, List<PanicData.EventBasis> active,
                                                   List<Observation> observations, boolean allow) {
        return new PanicData.Input(PANIC_NOW, 10L, ratingKey, state, signals, active, observations, allow);
    }

    private static BotContext persistentContext(Integer rating, List<BotVisibleEvent> events, PanicData.Input input) {
        return new BotContext(BOT_MEMBER_ID, PLAYER_ID, REFERENCE_PRICE_PT, List.of(REFERENCE_PRICE_PT),
                REFERENCE_PRICE_PT, null, RATING_BALANCE_UNIT, 100, 0, PARAMS,
                ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID, rating, 6800, 6800, events, null, input);
    }

    private static SignalSnapshot ratingOrder(long id, OrderSide side, long fixture) {
        PanicData.Basis basis = new PanicData.Basis(fixture, "rating-old-" + id,
                side == OrderSide.BUY ? 7800 : 6000, List.of());
        Signal signal = new Signal("PANIC:RATING:" + fixture + ":old-" + id,
                new OrderIntent(PLAYER_ID, side, 10000, 3), side == OrderSide.BUY ? 30_000_000 : 0,
                null, basis, BotOrderSignalStatus.PLACED, null);
        return new SignalSnapshot(id, signal, 100L + id, OrderStatus.PARTIALLY_FILLED, 2);
    }

    private static PanicData.EventBasis basisEvent(long id, EventType type) {
        return new PanicData.EventBasis(id, 10L, type, ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID);
    }

    private static SignalSnapshot eventOrder(long id, OrderSide side, List<PanicData.EventBasis> events) {
        Signal signal = new Signal("PANIC:EVENT:old-" + id,
                new OrderIntent(PLAYER_ID, side, 10000, 3), 0, null,
                new PanicData.Basis(10L, null, null, events), BotOrderSignalStatus.PLACED, null);
        return new SignalSnapshot(id, signal, 100L + id, OrderStatus.NEW, 3);
    }

    @Test void persistentFirstRatingEstablishesBaselineAndObservationWithoutValveOrder() {
        Observation observed = new Observation(BotObservationType.RATING, "rating-first", 10L, PANIC_NOW);
        Decision decision = strategy.evaluate(persistentContext(7800, List.of(),
                persistentInput("rating-first", null, List.of(), List.of(), List.of(observed), true)));
        assertTrue(decision.newOrders().isEmpty());
        assertNotNull(decision.panicState());
        assertTrue(decision.panicState().baselineSeen());
        assertEquals(7800, decision.panicState().buyRatingUpperBoundMilli());
        assertEquals(7800, decision.panicState().sellRatingLowerBoundMilli());
        assertEquals(List.of(observed), decision.observations());
        assertNull(decision.momentumState());
    }

    @Test void persistentNullRatingDoesNotEstablishBaseline() {
        Decision decision = strategy.evaluate(persistentContext(null, List.of(),
                persistentInput(null, null, List.of(), List.of(), List.of(), true)));
        assertNotNull(decision.panicState());
        assertFalse(decision.panicState().baselineSeen());
        assertNull(decision.panicState().lastRatingMilli());
    }

    @Test void persistentRatingReturnsFixedSignalAndAdvancesSavedWatermarks() {
        Decision decision = strategy.evaluate(persistentContext(7800, List.of(),
                persistentInput("rating-7800", savedState(6800,6800,6800), List.of(), List.of(), List.of(), true)));
        assertEquals(List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10200, 18)), decision.newOrders());
        assertEquals(BotOrderSignalStatus.PENDING, decision.signals().getFirst().status());
        assertEquals(decision.newOrders().getFirst(), decision.signals().getFirst().intent());
        assertEquals("rating-7800", decision.signals().getFirst().panicBasis().ratingSnapshotId());
        assertEquals(7800, decision.panicState().buyRatingUpperBoundMilli());
        assertEquals(6800, decision.panicState().sellRatingLowerBoundMilli());
    }

    @ParameterizedTest
    @ValueSource(ints = {6999,6800,6500})
    void buyRatingInvalidatesIndependentlyOfOppositeValveAndLowParticipation(int rating) {
        Decision decision = strategy.evaluate(persistentContext(rating, List.of(),
                persistentInput("rating-low", savedState(7800,7800,6000), List.of(ratingOrder(1, OrderSide.BUY,10)), List.of(), List.of(), false)));
        assertEquals(List.of(101L), decision.cancelOrderIds());
        assertEquals(BotOrderSignalStatus.INVALIDATED, decision.signals().getFirst().status());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void sellRatingInvalidatesAt6500EvenWithoutNewBuyStep() {
        Decision decision = strategy.evaluate(persistentContext(6500, List.of(),
                persistentInput("rating-neutral", savedState(6000,7800,6000), List.of(ratingOrder(2, OrderSide.SELL,10)), List.of(), List.of(), false)));
        assertEquals(List.of(102L), decision.cancelOrderIds());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void ratingBoundaryEqualityAndOtherFixtureOrderRemainValid() {
        Decision decision = strategy.evaluate(persistentContext(7000, List.of(),
                persistentInput("rating-7000", savedState(7800,7800,6000), List.of(ratingOrder(1, OrderSide.BUY,10), ratingOrder(2,OrderSide.SELL,11)), List.of(), List.of(), false)));
        assertTrue(decision.cancelOrderIds().isEmpty());
        Decision sell = strategy.evaluate(persistentContext(6499, List.of(),
                persistentInput("rating-6499", savedState(6000,7800,6000), List.of(ratingOrder(2,OrderSide.SELL,10)), List.of(), List.of(), false)));
        assertTrue(sell.cancelOrderIds().isEmpty());
    }

    @Test void newOppositeEventCancelsOldBuyRemainderBeforeSellIntent() {
        SignalSnapshot oldBuy = eventOrder(4, OrderSide.BUY, List.of(basisEvent(8, EventType.GOAL)));
        BotVisibleEvent injury = eventOf(9, EventType.INJURY);
        Decision decision = strategy.evaluate(persistentContext(null, List.of(injury),
                persistentInput(null, savedState(7800, 7800, 6800), List.of(oldBuy),
                        List.of(basisEvent(8, EventType.GOAL), basisEvent(9, EventType.INJURY)), List.of(), true)));

        assertEquals(List.of(104L), decision.cancelOrderIds());
        assertEquals(OrderSide.SELL, decision.newOrders().getFirst().side());
        assertTrue(decision.signals().stream().anyMatch(signal -> oldBuy.signal().key().equals(signal.key())
                && signal.status() == BotOrderSignalStatus.INVALIDATED));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void oppositeEventInvalidatesOldOrderEvenWhenNewSellIsSkipped(boolean allowNewOrders) {
        SignalSnapshot oldBuy = eventOrder(4, OrderSide.BUY, List.of(basisEvent(8, EventType.GOAL)));
        BotVisibleEvent injury = eventOf(9, EventType.INJURY);
        PanicData.Input input = persistentInput(null, savedState(7800, 7800, 6800), List.of(oldBuy),
                List.of(basisEvent(8, EventType.GOAL), basisEvent(9, EventType.INJURY)), List.of(), allowNewOrders);
        BotContext context = new BotContext(BOT_MEMBER_ID, PLAYER_ID, REFERENCE_PRICE_PT, List.of(REFERENCE_PRICE_PT),
                REFERENCE_PRICE_PT, null, RATING_BALANCE_UNIT, 0L, 0, PARAMS,
                ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID, null, 7800, 6800, List.of(injury), null, input);

        Decision decision = strategy.evaluate(context);

        assertEquals(List.of(104L), decision.cancelOrderIds());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void sameDirectionNewBasisKeepsOldOrderAndAddsOneBelowCap() {
        Decision decision = strategy.evaluate(persistentContext(7900, List.of(),
                persistentInput("rating-7900", savedState(7800,7800,6800), List.of(ratingOrder(1,OrderSide.BUY,10)), List.of(), List.of(), true)));
        assertTrue(decision.cancelOrderIds().isEmpty());
        assertEquals(List.of(new OrderIntent(PLAYER_ID,OrderSide.BUY,10200,2)), decision.newOrders());
        assertEquals(1, decision.signals().size());
    }

    @Test void threeActiveSameDirectionOrdersConsumeNewOpportunityWithoutReplacement() {
        Decision decision = strategy.evaluate(persistentContext(7900, List.of(),
                persistentInput("rating-cap", savedState(7800,7800,6800),
                        List.of(ratingOrder(1,OrderSide.BUY,10),ratingOrder(2,OrderSide.BUY,10),ratingOrder(3,OrderSide.BUY,10)), List.of(), List.of(), true)));
        assertTrue(decision.newOrders().isEmpty());
        assertTrue(decision.cancelOrderIds().isEmpty());
        assertEquals(BotOrderSignalStatus.SKIPPED, decision.signals().getFirst().status());
        assertNull(decision.signals().getFirst().intent());
        assertEquals(7900, decision.panicState().buyRatingUpperBoundMilli());
    }

    @Test void badEventSuppressionStillAdvancesRatingWatermarkAndObservations() {
        BotVisibleEvent injury = eventOf(9,EventType.INJURY);
        Observation eventSeen = new Observation(BotObservationType.EVENT,"9",10L,PANIC_NOW);
        Observation ratingSeen = new Observation(BotObservationType.RATING,"rating-suppressed",10L,PANIC_NOW);
        Decision decision = strategy.evaluate(persistentContext(7800,List.of(injury),
                persistentInput("rating-suppressed", savedState(6800,6800,6800), List.of(),List.of(basisEvent(9,EventType.INJURY)),List.of(eventSeen,ratingSeen),true)));
        assertEquals(1, decision.newOrders().size());
        assertEquals(OrderSide.SELL, decision.newOrders().getFirst().side());
        assertEquals(7800, decision.panicState().buyRatingUpperBoundMilli());
        assertTrue(decision.signals().stream().anyMatch(s -> s.status() == BotOrderSignalStatus.SKIPPED && s.panicBasis().ratingSnapshotId() != null));
        assertEquals(List.of(eventSeen,ratingSeen),decision.observations());
    }

    @Test void retainedFtStateDoesNotResetAndDoesNotRepeatOldRating() {
        PanicData.State state = savedState(7800,7800,6800);
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,state,List.of(ratingOrder(1,OrderSide.BUY,10)),List.of(),List.of(),true)));
        assertEquals(state, decision.panicState());
        assertTrue(decision.cancelOrderIds().isEmpty());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void repeatedRatingSignalNeverProducesDuplicateIntentEvenWithStaleState() {
        SignalSnapshot old = ratingOrder(1,OrderSide.BUY,10);
        Decision first = strategy.evaluate(persistentContext(7800,List.of(),
                persistentInput("rating-repeat",savedState(6800,6800,6800),List.of(),List.of(),List.of(),true)));
        SignalSnapshot previous = new SignalSnapshot(9,first.signals().getFirst(),null,null,0);
        Decision repeated = strategy.evaluate(persistentContext(7800,List.of(),
                persistentInput("rating-repeat",savedState(6800,6800,6800),List.of(previous,old),List.of(),List.of(),true)));
        assertTrue(repeated.newOrders().isEmpty());
    }

    @Test void correctedEventBasisCancelsPendingAndPlacedRemainderOnLowTick() {
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(basisEvent(8,EventType.GOAL)));
        SignalSnapshot pending = new SignalSnapshot(5,original.signal(),null,null,0);
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(original,pending),List.of(basisEvent(18,EventType.VAR_CANCEL)),List.of(),false)));
        assertEquals(List.of(104L),decision.cancelOrderIds());
        assertEquals(BotOrderSignalStatus.INVALIDATED,decision.signals().getFirst().status());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void eventJointBasisUsesOneSignalWithOriginalEventEvidence() {
        List<BotVisibleEvent> events = List.of(eventOf(8,EventType.GOAL),eventOf(9,EventType.ASSIST));
        Decision decision = strategy.evaluate(persistentContext(null,events,
                persistentInput(null,savedState(6800,6800,6800),List.of(),List.of(basisEvent(8,EventType.GOAL),basisEvent(9,EventType.ASSIST)),List.of(),true)));
        assertEquals(1,decision.newOrders().size());
        assertEquals(10,decision.newOrders().getFirst().quantity());
        assertEquals(2,decision.signals().getFirst().panicBasis().events().size());
        assertEquals(102_000_000,decision.signals().getFirst().budgetUnit());
    }

    @Test void oneCorrectedJointEventCancelsWholeOriginalOrderWithoutRebudgetingSurvivors() {
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(basisEvent(8,EventType.GOAL),basisEvent(9,EventType.ASSIST)));
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(original),
                        List.of(basisEvent(8,EventType.GOAL),basisEvent(19,EventType.VAR_CANCEL)),List.of(),true)));
        assertEquals(List.of(104L),decision.cancelOrderIds());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void canonicalProviderReplacementWithIdenticalMeaningKeepsOrder() {
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(basisEvent(8,EventType.GOAL)));
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(original),List.of(basisEvent(18,EventType.GOAL)),List.of(),false)));
        assertTrue(decision.cancelOrderIds().isEmpty());
    }

    @Test void noRevalidationMemoryAloneDoesNotCancelEventOrder() {
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(basisEvent(8,EventType.GOAL)));
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(original),List.of(),List.of(),false)));
        assertTrue(decision.cancelOrderIds().isEmpty());
    }

    @Test void correctedJointOrderDoesNotRebudgetAlreadyConsumedSurvivingEvent() {
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(basisEvent(8,EventType.GOAL),basisEvent(9,EventType.ASSIST)));
        Decision decision = strategy.evaluate(persistentContext(null,List.of(eventOf(8,EventType.GOAL)),
                persistentInput(null,savedState(6800,6800,6800),List.of(original),
                        List.of(basisEvent(8,EventType.GOAL),basisEvent(19,EventType.VAR_CANCEL)),List.of(),true)));
        assertEquals(List.of(104L),decision.cancelOrderIds());
        assertTrue(decision.newOrders().isEmpty());
    }

    @Test void standaloneNewsEventWithNullFixtureKeepsItsOriginalBasis() {
        PanicData.EventBasis news = new PanicData.EventBasis(12,null,EventType.RETURN,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID);
        Observation observed = new Observation(BotObservationType.EVENT,"12",null,PANIC_NOW);
        PanicData.Input input = new PanicData.Input(PANIC_NOW,null,null,null,List.of(),List.of(news),List.of(observed),true);
        Decision decision = strategy.evaluate(persistentContext(null,List.of(eventOf(12,EventType.RETURN)),input));
        assertEquals(1,decision.newOrders().size());
        assertNull(decision.panicState());
        assertNull(decision.signals().getFirst().panicBasis().fixtureId());
        assertNull(decision.signals().getFirst().panicBasis().events().getFirst().fixtureId());
        assertEquals(List.of(observed),decision.observations());
    }

    @Test void originalEventRowSemanticChangeCannotBeMaskedByAnotherIdenticalGoal() {
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(basisEvent(8,EventType.GOAL)));
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(original),
                        List.of(basisEvent(8,EventType.VAR_CANCEL),basisEvent(18,EventType.GOAL)),List.of(),false)));
        assertEquals(List.of(104L),decision.cancelOrderIds());
    }

    @Test void pendingCountsTowardCapAndEventGetsOnlyRemainingSlotBeforeValve() {
        SignalSnapshot placed = ratingOrder(1,OrderSide.BUY,10);
        Signal old = ratingOrder(2,OrderSide.BUY,10).signal();
        Signal pendingSignal = new Signal(old.key(),old.intent(),old.budgetUnit(),null,old.panicBasis(),BotOrderSignalStatus.PENDING,null);
        SignalSnapshot pending = new SignalSnapshot(2,pendingSignal,null,null,0);
        Decision decision = strategy.evaluate(persistentContext(7900,List.of(eventOf(20,EventType.GOAL)),
                persistentInput("rating-slot",savedState(7800,7800,6800),List.of(placed,pending),
                        List.of(basisEvent(20,EventType.GOAL)),List.of(),true)));
        assertEquals(1,decision.newOrders().size());
        assertEquals(5,decision.newOrders().getFirst().quantity());
        assertEquals(1,decision.signals().stream().filter(s -> s.status() == BotOrderSignalStatus.PENDING).count());
        assertEquals(1,decision.signals().stream().filter(s -> s.status() == BotOrderSignalStatus.SKIPPED).count());
        assertEquals(7900,decision.panicState().buyRatingUpperBoundMilli());
    }

    @Test void laterGoalAtDifferentMinuteCannotReplaceCanceledOriginalEvent() {
        PanicData.EventBasis first = new PanicData.EventBasis(8,10L,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,null,null,30,null);
        PanicData.EventBasis later = new PanicData.EventBasis(18,10L,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,null,null,40,null);
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(first));
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(original),List.of(later),List.of(),false)));
        assertEquals(List.of(104L),decision.cancelOrderIds());
    }

    @Test void explicitSupersedingCancellationWinsOverCanonicalLookalike() {
        PanicData.EventBasis first = new PanicData.EventBasis(8,10L,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,null,null,30,null);
        PanicData.EventBasis duplicate = new PanicData.EventBasis(18,10L,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,null,null,30,null);
        PanicData.EventBasis canceled = new PanicData.EventBasis(19,10L,EventType.VAR_CANCEL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,30,8L);
        SignalSnapshot original = eventOrder(4,OrderSide.BUY,List.of(first));
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(original),List.of(duplicate,canceled),List.of(),false)));
        assertEquals(List.of(104L),decision.cancelOrderIds());
    }

    @Test void lowNonParticipatingRatingStillConsumesObservationAndWatermark() {
        Observation seen = new Observation(BotObservationType.RATING,"rating-low-tick",10L,PANIC_NOW);
        Decision decision = strategy.evaluate(persistentContext(7900,List.of(),
                persistentInput("rating-low-tick",savedState(7800,7800,6800),List.of(),List.of(),List.of(seen),false)));
        assertTrue(decision.newOrders().isEmpty());
        assertEquals(BotOrderSignalStatus.SKIPPED,decision.signals().getFirst().status());
        assertEquals(BotDecisionReason.NOT_PARTICIPATING,decision.signals().getFirst().reason());
        assertEquals(7900,decision.panicState().buyRatingUpperBoundMilli());
        assertEquals(List.of(seen),decision.observations());
    }

    @Test void firstRatingBaselineDoesNotSuppressIndependentEventOrder() {
        Decision decision = strategy.evaluate(persistentContext(8000,List.of(eventOf(20,EventType.GOAL)),
                persistentInput("rating-first-event",null,List.of(),List.of(basisEvent(20,EventType.GOAL)),List.of(),true)));
        assertEquals(List.of(new OrderIntent(PLAYER_ID,OrderSide.BUY,10200,5)),decision.newOrders());
        assertEquals(1,decision.signals().size());
        assertEquals(8000,decision.panicState().buyRatingUpperBoundMilli());
        assertEquals(8000,decision.panicState().sellRatingLowerBoundMilli());
    }

    @Test void otherFixtureStateEstablishesNewFixtureBaseline() {
        PanicData.State another = new PanicData.State(11,true,6800,7800,6000,PLAYER_TEAM_ID);
        Decision decision = strategy.evaluate(persistentContext(8000,List.of(),
                persistentInput("rating-new-fixture",another,List.of(),List.of(),List.of(),true)));
        assertTrue(decision.newOrders().isEmpty());
        assertEquals(10,decision.panicState().fixtureId());
        assertEquals(8000,decision.panicState().buyRatingUpperBoundMilli());
        assertEquals(8000,decision.panicState().sellRatingLowerBoundMilli());
    }

    @Test void pendingRatingInvalidationEndsKeyWithoutInventingOrderId() {
        Signal old = ratingOrder(1,OrderSide.BUY,10).signal();
        Signal pending = new Signal(old.key(),old.intent(),old.budgetUnit(),null,old.panicBasis(),BotOrderSignalStatus.PENDING,null);
        Decision decision = strategy.evaluate(persistentContext(6800,List.of(),
                persistentInput("rating-pending-invalid",savedState(7800,7800,6800),
                        List.of(new SignalSnapshot(1,pending,null,null,0)),List.of(),List.of(),false)));
        assertTrue(decision.cancelOrderIds().isEmpty());
        assertEquals(BotOrderSignalStatus.INVALIDATED,decision.signals().getFirst().status());
        assertEquals(old.key(),decision.signals().getFirst().key());
    }

    @Test void newValidOppositeRatingCancelsOldRemainderAndFixesOneNewIntent() {
        Decision decision = strategy.evaluate(persistentContext(6000,List.of(),
                persistentInput("rating-new-sell",savedState(7800,7800,6800),
                        List.of(ratingOrder(1,OrderSide.BUY,10)),List.of(),List.of(),true)));
        assertEquals(List.of(101L),decision.cancelOrderIds());
        assertEquals(List.of(new OrderIntent(PLAYER_ID,OrderSide.SELL,9800,10)),decision.newOrders());
        assertEquals(1,decision.signals().stream().filter(s -> s.status() == BotOrderSignalStatus.PENDING).count());
    }

    @Test void knownMinuteCanonicalReplacementKeepsOrderAndPreservesBasisTime() {
        PanicData.EventBasis first = new PanicData.EventBasis(8,10L,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,null,null,30,null);
        PanicData.EventBasis duplicate = new PanicData.EventBasis(18,10L,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,null,null,30,null);
        Decision decision = strategy.evaluate(persistentContext(null,List.of(),
                persistentInput(null,savedState(6800,6800,6800),List.of(eventOrder(4,OrderSide.BUY,List.of(first))),List.of(duplicate),List.of(),false)));
        assertTrue(decision.cancelOrderIds().isEmpty());
    }

    @Test void zeroAssetsConsumesRatingAndEventOpportunitiesWithoutPendingIntent() {
        PanicData.Input input = persistentInput("rating-empty",savedState(6800,6800,6800),List.of(),
                List.of(basisEvent(20,EventType.GOAL)),List.of(),true);
        BotContext empty = new BotContext(BOT_MEMBER_ID,PLAYER_ID,REFERENCE_PRICE_PT,List.of(REFERENCE_PRICE_PT),
                REFERENCE_PRICE_PT,null,0,0,25,PARAMS,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,
                7800,6800,6800,List.of(eventOf(20,EventType.GOAL)),null,input);
        Decision decision = strategy.evaluate(empty);
        assertTrue(decision.newOrders().isEmpty());
        assertEquals(2,decision.signals().size());
        assertTrue(decision.signals().stream().allMatch(s -> s.status() == BotOrderSignalStatus.SKIPPED && s.intent() == null));
        assertEquals(7800,decision.panicState().buyRatingUpperBoundMilli());
    }

    @Test void varCancellationOriginalScoringMetadataSurvivesInFixedEventBasis() {
        BotVisibleEvent cancellation = eventOf(EventType.VAR_CANCEL,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,
                EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID);
        PanicData.EventBasis current = new PanicData.EventBasis(1,10L,EventType.VAR_CANCEL,
                ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID,EventType.GOAL,ASSIGNED_EXTERNAL_PLAYER_ID,30,8L);
        Decision decision = strategy.evaluate(persistentContext(null,List.of(cancellation),
                persistentInput(null,savedState(6800,6800,6800),List.of(),List.of(current),List.of(),true)));
        PanicData.EventBasis basis = decision.signals().getFirst().panicBasis().events().getFirst();
        assertEquals(EventType.GOAL,basis.supersededEventType());
        assertEquals(ASSIGNED_EXTERNAL_PLAYER_ID,basis.supersededExternalPlayerId());
        assertEquals(30,basis.minute());
        assertEquals(8L,basis.supersedesEventId());
        assertEquals(OrderSide.SELL,decision.newOrders().getFirst().side());
    }

    @Test void standaloneNewsBasisDoesNotInheritRetainedFtFixture() {
        PanicData.EventBasis news = new PanicData.EventBasis(12,null,EventType.RETURN,ASSIGNED_EXTERNAL_PLAYER_ID,PLAYER_TEAM_ID);
        Decision decision = strategy.evaluate(persistentContext(null,List.of(eventOf(12,EventType.RETURN)),
                persistentInput(null,savedState(7800,7800,6800),List.of(),List.of(news),List.of(),true)));
        assertEquals(10,decision.panicState().fixtureId());
        assertNull(decision.signals().getFirst().panicBasis().fixtureId());
        assertNull(decision.signals().getFirst().panicBasis().events().getFirst().fixtureId());
    }

    private static BotContext contextWith(List<BotVisibleEvent> events) {
        return context(BOT_MEMBER_ID, AVAILABLE_BALANCE_UNIT, AVAILABLE_QUANTITY, null, events);
    }

    private static BotContext contextWithParams(List<BotVisibleEvent> events, JsonNode params) {
        return new BotContext(
                BOT_MEMBER_ID,
                PLAYER_ID,
                REFERENCE_PRICE_PT,
                List.of(REFERENCE_PRICE_PT),
                REFERENCE_PRICE_PT,
                null,
                AVAILABLE_BALANCE_UNIT,
                AVAILABLE_QUANTITY,
                0,
                params,
                ASSIGNED_EXTERNAL_PLAYER_ID,
                PLAYER_TEAM_ID,
                null,
                INITIAL_BUY_RATING_UPPER_BOUND_MILLI,
                INITIAL_SELL_RATING_LOWER_BOUND_MILLI,
                events
        , null, null);
    }

    private static BotContext ratingContext(long botMemberId, Integer ratingMilli, long quantity) {
        return ratingContext(
                botMemberId, ratingMilli, quantity,
                INITIAL_BUY_RATING_UPPER_BOUND_MILLI, INITIAL_SELL_RATING_LOWER_BOUND_MILLI);
    }

    private static BotContext ratingContext(
            long botMemberId,
            Integer ratingMilli,
            long quantity,
            int buyRatingUpperBoundMilli,
            int sellRatingLowerBoundMilli
    ) {
        return context(
                botMemberId, RATING_BALANCE_UNIT, quantity, ratingMilli,
                buyRatingUpperBoundMilli, sellRatingLowerBoundMilli, List.of());
    }

    private static BotContext context(
            long botMemberId,
            long availableBalanceUnit,
            long availableQuantity,
            Integer ratingMilli,
            List<BotVisibleEvent> events
    ) {
        return context(
                botMemberId, availableBalanceUnit, availableQuantity, ratingMilli,
                INITIAL_BUY_RATING_UPPER_BOUND_MILLI, INITIAL_SELL_RATING_LOWER_BOUND_MILLI, events);
    }

    private static BotContext context(
            long botMemberId,
            long availableBalanceUnit,
            long availableQuantity,
            Integer ratingMilli,
            int buyRatingUpperBoundMilli,
            int sellRatingLowerBoundMilli,
            List<BotVisibleEvent> events
    ) {
        return new BotContext(
                botMemberId,
                PLAYER_ID,
                REFERENCE_PRICE_PT,
                List.of(REFERENCE_PRICE_PT),
                REFERENCE_PRICE_PT,
                null,
                availableBalanceUnit,
                availableQuantity,
                0,
                PARAMS,
                ASSIGNED_EXTERNAL_PLAYER_ID,
                PLAYER_TEAM_ID,
                ratingMilli,
                buyRatingUpperBoundMilli,
                sellRatingLowerBoundMilli,
                events
        , null, null);
    }

    private static BotVisibleEvent assignedPlayerEvent(EventType type) {
        return eventOf(type);
    }

    private static BotVisibleEvent eventOf(EventType type) {
        return eventOf(type, ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID, null, null);
    }

    private static BotVisibleEvent eventOf(long eventId, EventType type) {
        return new BotVisibleEvent(
                eventId, type, ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID, null, null);
    }

    private static BotVisibleEvent eventOf(
            EventType type,
            Long externalPlayerId,
            Long externalTeamId,
            EventType supersededEventType,
            Long supersededExternalPlayerId
    ) {
        return new BotVisibleEvent(
                1L,
                type,
                externalPlayerId,
                externalTeamId,
                supersededEventType,
                supersededExternalPlayerId
        );
    }

}
