package com.dfkef.footballstock.bot.engine;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.player.domain.Player;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import tools.jackson.databind.ObjectMapper;

/** {@link BotEngine}의 취소-재평가 순회 계약을 구현 전에 보관한다. */
@Disabled("BotEngine 틱 순회와 전략 연결 구현 후 활성화")
class BotEngineTest {

    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");
    private static final long PLAYER_ID = 7L;

    private final BotConfigRepository botConfigRepository = mock(BotConfigRepository.class);
    private final BotContextFactory botContextFactory = mock(BotContextFactory.class);
    private final OrderService orderService = mock(OrderService.class);
    private final BotEngine engine = new BotEngine(
            botConfigRepository,
            botContextFactory,
            orderService,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    @DisplayName("직전 주문을 취소한 자산으로 평가한 뒤 새 주문을 제출한다")
    void cancelsEvaluatesAndSubmitsInOrder() {
        BotConfig bot = bot(44L);
        BotContextFactory.TickSnapshot snapshot = snapshot();
        BotContext context = reliefBuyContext(44L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(context);

        engine.tick();

        InOrder order = inOrder(orderService, botContextFactory);
        order.verify(orderService).cancelActiveOrders(44L, PLAYER_ID);
        order.verify(botContextFactory).create(bot, snapshot);
        order.verify(orderService).placeOrder(
                44L,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)
        );
    }

    @Test
    @DisplayName("연속 틱은 시작점만 한 칸씩 옮기고 같은 규칙으로 순회한다")
    void rotatesIterationStartDeterministically() {
        BotConfig first = bot(41L);
        BotConfig second = bot(42L);
        BotConfig third = bot(43L);
        List<BotConfig> bots = List.of(first, second, third);
        BotContextFactory.TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(bots);
        when(botContextFactory.loadTickSnapshot(bots)).thenReturn(snapshot);
        bots.forEach(bot -> when(botContextFactory.create(bot, snapshot))
                .thenReturn(neutralContext(bot.getBotId())));

        engine.tick();
        engine.tick();

        InOrder order = inOrder(orderService);
        order.verify(orderService).cancelActiveOrders(41L, PLAYER_ID);
        order.verify(orderService).cancelActiveOrders(42L, PLAYER_ID);
        order.verify(orderService).cancelActiveOrders(43L, PLAYER_ID);
        order.verify(orderService).cancelActiveOrders(42L, PLAYER_ID);
        order.verify(orderService).cancelActiveOrders(43L, PLAYER_ID);
        order.verify(orderService).cancelActiveOrders(41L, PLAYER_ID);
    }

    @Test
    @DisplayName("한 봇의 주문 거절이 다음 봇의 주문 제출을 막지 않는다")
    void isolatesRejectedOrderFromOtherBots() {
        BotConfig first = bot(41L);
        BotConfig second = bot(42L);
        List<BotConfig> bots = List.of(first, second);
        BotContextFactory.TickSnapshot snapshot = snapshot();
        OrderRequest request = new OrderRequest(PLAYER_ID, OrderSide.BUY, 10_200L, 2L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(bots);
        when(botContextFactory.loadTickSnapshot(bots)).thenReturn(snapshot);
        when(botContextFactory.create(first, snapshot)).thenReturn(reliefBuyContext(41L));
        when(botContextFactory.create(second, snapshot)).thenReturn(reliefBuyContext(42L));
        doThrow(new BusinessException(ErrorCode.INSUFFICIENT_BALANCE))
                .when(orderService).placeOrder(41L, request);

        engine.tick();

        verify(orderService).placeOrder(42L, request);
    }

    private BotConfig bot(long botId) {
        BotConfig bot = mock(BotConfig.class);
        Player player = mock(Player.class);
        when(bot.getBotId()).thenReturn(botId);
        when(bot.getPlayer()).thenReturn(player);
        when(bot.getStrategy()).thenReturn("PANIC");
        when(player.getId()).thenReturn(PLAYER_ID);
        return bot;
    }

    private BotContext reliefBuyContext(long botId) {
        return context(botId, List.of(new BotVisibleEvent(
                1L, EventType.GOAL, 276L, 50L, null, null)));
    }

    private BotContext neutralContext(long botId) {
        return context(botId, List.of());
    }

    private BotContext context(long botId, List<BotVisibleEvent> events) {
        return new BotContext(
                botId,
                PLAYER_ID,
                10_000L,
                408_000_000L,
                40L,
                new ObjectMapper().readTree(
                        "{\"dumpRate\":0.05,\"dumpPortion\":0.5,\"buyPortion\":0.05}"),
                50L,
                null,
                events
        );
    }

    private BotContextFactory.TickSnapshot snapshot() {
        return new BotContextFactory.TickSnapshot(
                NOW, Map.of(), Map.of(), Map.of(), List.of(), Map.of());
    }
}
