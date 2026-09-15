package com.dfkef.footballstock.bot.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import java.util.List;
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
    private static final int INITIAL_BUY_WATERMARK_MILLI = 7_500;
    private static final int INITIAL_SELL_WATERMARK_MILLI = 6_000;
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

        assertTrue(strategy.evaluate(ctx).isEmpty());
    }

    @Test
    @DisplayName("INJURY가 보이면 현재가보다 5% 낮게 보유량의 50%를 매도한다")
    void injuryCreatesPanicSellIntent() {
        BotContext ctx = contextWith(List.of(eventOf(EventType.INJURY)));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(ctx)
        );
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, names = {"RED_CARD", "SUSPENSION"})
    @DisplayName("담당 선수의 RED_CARD·SUSPENSION도 투매한다")
    void assignedPlayerOtherBadEventCreatesPanicSellIntent(EventType eventType) {
        BotContext ctx = contextWith(List.of(eventOf(eventType)));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(ctx)
        );
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, names = {"GOAL", "ASSIST", "RETURN"})
    @DisplayName("GOAL·ASSIST·RETURN이 보이면 현재가보다 2% 높게 가용 현금의 5%만큼 매수한다")
    void goodEventCreatesReliefBuyIntent(EventType eventType) {
        BotContext ctx = contextWith(List.of(eventOf(eventType)));

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)),
                strategy.evaluate(ctx)
        );
    }

    @Test
    @DisplayName("상대 팀 선수의 GOAL은 담당 선수에게 악재다")
    void opponentGoalCreatesPanicSellIntent() {
        BotVisibleEvent opponentGoal = eventOf(
                EventType.GOAL, OTHER_EXTERNAL_PLAYER_ID, OPPONENT_TEAM_ID, null, null);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(contextWith(List.of(opponentGoal)))
        );
    }

    @Test
    @DisplayName("동료의 GOAL은 담당 선수에게 중립이다")
    void teammateGoalCreatesNoIntent() {
        BotVisibleEvent teammateGoal = eventOf(
                EventType.GOAL, OTHER_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID, null, null);

        assertTrue(strategy.evaluate(contextWith(List.of(teammateGoal))).isEmpty());
    }

    @ParameterizedTest
    @EnumSource(value = EventType.class, mode = EnumSource.Mode.EXCLUDE, names = "GOAL")
    @DisplayName("타인의 GOAL 이외 이벤트는 모두 중립이다")
    void otherPlayersNonGoalEventCreatesNoIntent(EventType eventType) {
        BotVisibleEvent event = eventOf(
                eventType, OTHER_EXTERNAL_PLAYER_ID, OPPONENT_TEAM_ID, null, null);

        assertTrue(strategy.evaluate(contextWith(List.of(event))).isEmpty());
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
                strategy.evaluate(contextWith(List.of(cancellation)))
        );
    }

    @Test
    @DisplayName("담당 선수의 퇴장 취소는 투매하지 않는다")
    void assignedPlayerRedCardCancellationCreatesNoIntent() {
        BotVisibleEvent cancellation = eventOf(
                EventType.VAR_CANCEL, ASSIGNED_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID,
                EventType.RED_CARD, ASSIGNED_EXTERNAL_PLAYER_ID);

        assertTrue(strategy.evaluate(contextWith(List.of(cancellation))).isEmpty());
    }

    @Test
    @DisplayName("원본 득점 선수가 담당 선수여도 취소 행 선수가 타인이면 중립이다")
    void otherPlayersCancellationOfAssignedPlayersGoalCreatesNoIntent() {
        BotVisibleEvent cancellation = eventOf(
                EventType.VAR_CANCEL, OTHER_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID,
                EventType.GOAL, ASSIGNED_EXTERNAL_PLAYER_ID);

        assertTrue(strategy.evaluate(contextWith(List.of(cancellation))).isEmpty());
    }

    @Test
    @DisplayName("득점자 변경은 옛 득점자에게 악재다")
    void scoringPlayerChangeCreatesPanicSellIntentForOldScorer() {
        BotVisibleEvent scoringPlayerChange = eventOf(
                EventType.GOAL, OTHER_EXTERNAL_PLAYER_ID, PLAYER_TEAM_ID,
                EventType.GOAL, ASSIGNED_EXTERNAL_PLAYER_ID);

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 20L)),
                strategy.evaluate(contextWith(List.of(scoringPlayerChange)))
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
                strategy.evaluate(ctx)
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
                strategy.evaluate(ctx)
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
                strategy.evaluate(ctx)
        );
    }

    @Test
    @DisplayName("6.8을 본 뒤 7.5가 되면 기준가보다 2% 높게 매수한다")
    void ratingSevenPointFiveAfterSixPointEightCreatesBuy() {
        List<OrderIntent> intentList = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_500, 100L, 6_800, 6_800));

        assertEquals(OrderSide.BUY, intentList.getFirst().side());
        assertEquals(10_200L, intentList.getFirst().price());
    }

    @Test
    @DisplayName("6.8을 본 뒤 8.0이면 7.5일 때보다 많이 매수한다")
    void ratingEightCreatesMoreBuyThanSevenPointFive() {
        long atSevenPointFive = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_500, 100L, 6_800, 6_800)).getFirst().quantity();
        long atEight = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 8_000, 100L, 6_800, 6_800)).getFirst().quantity();

        assertTrue(atEight > atSevenPointFive);
    }

    @Test
    @DisplayName("6.8을 본 뒤 6.2가 되면 기준가보다 2% 낮게 매도한다")
    void ratingSixPointTwoAfterSixPointEightCreatesSell() {
        List<OrderIntent> intentList = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_200, 100L, 6_800, 6_800));

        assertEquals(OrderSide.SELL, intentList.getFirst().side());
        assertEquals(9_800L, intentList.getFirst().price());
    }

    @Test
    @DisplayName("6.8을 본 뒤 5.5면 6.2일 때보다 많이 매도한다")
    void ratingFivePointFiveCreatesMoreSellThanSixPointTwo() {
        long atSixPointTwo = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_200, 100L, 6_800, 6_800)).getFirst().quantity();
        long atFivePointFive = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 5_500, 100L, 6_800, 6_800)).getFirst().quantity();

        assertTrue(atFivePointFive > atSixPointTwo);
    }

    @ParameterizedTest
    @ValueSource(ints = {6_500, 6_800, 6_999})
    @DisplayName("6.8을 본 뒤 1인분 구간 안에서는 주문하지 않는다")
    void ratingInNeutralRangeCreatesNoIntent(int ratingMilli) {
        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, ratingMilli, 100L, 6_800, 6_800)).isEmpty());
    }

    @Test
    @DisplayName("공포봇 설정에 dumpRate가 없으면 대체값으로 매도하지 않고 멈춘다")
    void missingDumpRateFailsInsteadOfUsingFallback() {
        JsonNode missingDumpRate = new ObjectMapper().readTree(
                "{\"dumpPortion\":0.30,\"buyPortion\":0.05}");

        assertThrows(JsonNodeException.class, () -> strategy.evaluate(
                contextWithParams(List.of(eventOf(EventType.INJURY)), missingDumpRate)));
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
                BOT_MEMBER_ID, ratingMilli, 100L, 6_500, 6_500));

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
                BOT_MEMBER_ID, 6_800, 100L, 6_800, 6_800)).isEmpty());

        List<OrderIntent> buyIntents = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_800, 100L, 6_800, 6_800));
        assertEquals(OrderSide.BUY, buyIntents.getFirst().side());

        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_800, 100L, 7_800, 6_800)).isEmpty());

        List<OrderIntent> sellIntents = strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 6_000, 100L, 7_800, 6_800));
        assertEquals(OrderSide.SELL, sellIntents.getFirst().side());
    }

    @Test
    @DisplayName("평점이 없으면 밸브와 워터마크를 멈춘다")
    void nullRatingStopsValveAndWatermark() {
        assertTrue(strategy.evaluate(ratingContext(BOT_MEMBER_ID, null, 100L)).isEmpty());

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)),
                strategy.evaluate(ratingContext(BOT_MEMBER_ID, 7_600, 100L))
        );
    }

    @Test
    @DisplayName("매도 계단을 계산해도 수량이 0주면 조용히 생략한다")
    void zeroQuantitySellStepIsSkipped() {
        assertTrue(strategy.evaluate(ratingContext(BOT_MEMBER_ID, 5_900, 49L)).isEmpty());
    }

    @Test
    @DisplayName("평점이 워터마크 아래로 내려갔다가 오르면 새로 높아진 계단만 추가한다")
    void buyWatermarkOnlyAddsNewSteps() {
        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 6L)),
                strategy.evaluate(ratingContext(BOT_MEMBER_ID, 7_800, 100L))
        );
        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 7_500, 100L, 7_800, 6_000)).isEmpty());
        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)),
                strategy.evaluate(ratingContext(
                        BOT_MEMBER_ID, 7_900, 100L, 7_800, 6_000))
        );
    }

    @Test
    @DisplayName("평점 워터마크는 봇마다 독립적이다")
    void ratingWatermarkIsIndependentPerBot() {
        List<OrderIntent> expected = List.of(
                new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 6L));

        assertEquals(expected, strategy.evaluate(ratingContext(BOT_MEMBER_ID, 7_800, 100L)));
        assertEquals(expected, strategy.evaluate(ratingContext(OTHER_BOT_MEMBER_ID, 7_800, 100L)));
    }

    @Test
    @DisplayName("같은 틱에 악재와 매수 밸브가 겹치면 악재만 내고 밸브 워터마크는 전진한다")
    void badEventWinsOverBuyValveAndAdvancesWatermark() {
        BotContext sameTick = context(
                BOT_MEMBER_ID,
                RATING_BALANCE_UNIT,
                100L,
                8_000,
                List.of(assignedPlayerEvent(EventType.INJURY))
        );

        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.SELL, 9_500L, 50L)),
                strategy.evaluate(sameTick)
        );
        assertTrue(strategy.evaluate(ratingContext(
                BOT_MEMBER_ID, 8_000, 100L, 8_000, 6_000)).isEmpty());
        assertEquals(
                List.of(new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)),
                strategy.evaluate(ratingContext(
                        BOT_MEMBER_ID, 8_100, 100L, 8_000, 6_000))
        );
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
                strategy.evaluate(sameTick)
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
                strategy.evaluate(sameTick)
        );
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
                INITIAL_BUY_WATERMARK_MILLI,
                INITIAL_SELL_WATERMARK_MILLI,
                events
        );
    }

    private static BotContext ratingContext(long botMemberId, Integer ratingMilli, long quantity) {
        return ratingContext(
                botMemberId, ratingMilli, quantity,
                INITIAL_BUY_WATERMARK_MILLI, INITIAL_SELL_WATERMARK_MILLI);
    }

    private static BotContext ratingContext(
            long botMemberId,
            Integer ratingMilli,
            long quantity,
            int buyWatermarkMilli,
            int sellWatermarkMilli
    ) {
        return context(
                botMemberId, RATING_BALANCE_UNIT, quantity, ratingMilli,
                buyWatermarkMilli, sellWatermarkMilli, List.of());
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
                INITIAL_BUY_WATERMARK_MILLI, INITIAL_SELL_WATERMARK_MILLI, events);
    }

    private static BotContext context(
            long botMemberId,
            long availableBalanceUnit,
            long availableQuantity,
            Integer ratingMilli,
            int buyWatermarkMilli,
            int sellWatermarkMilli,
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
                buyWatermarkMilli,
                sellWatermarkMilli,
                events
        );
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
