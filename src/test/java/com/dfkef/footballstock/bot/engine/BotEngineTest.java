package com.dfkef.footballstock.bot.engine;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.repository.MarketMakerStateRepository;
import com.dfkef.footballstock.bot.service.ValueTradingCycleService;
import com.dfkef.footballstock.bot.strategy.FairValueCalculator;
import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.strategy.MomentumStrategy;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.bot.strategy.ValueInvestorStrategy;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import tools.jackson.databind.ObjectMapper;

/** {@link BotEngine}의 취소-재평가 순회 계약을 검증한다. */
class BotEngineTest {

    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");
    private static final long PLAYER_ID = 7L;

    private final BotConfigRepository botConfigRepository = mock(BotConfigRepository.class);
    private final BotContextFactory botContextFactory = mock(BotContextFactory.class);
    private final OrderService orderService = mock(OrderService.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private final BotEngine engine = new BotEngine(
            botConfigRepository,
            botContextFactory,
            orderService,
            marketConfigService,
            new ValueInvestorStrategy(new FairValueCalculator()),
            new MomentumStrategy(),
            new PanicStrategy(),
            new MarketMakerStrategy(),
            mock(MarketMakerStateRepository.class),
            mock(ValueTradingCycleService.class),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    @DisplayName("직전 주문을 취소한 자산으로 평가한 뒤 새 주문을 제출한다")
    void cancelsEvaluatesAndSubmitsInOrder() {
        BotConfig bot = bot(44L);
        TickSnapshot snapshot = snapshot();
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
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(bots);
        when(botContextFactory.loadTickSnapshot(bots)).thenReturn(snapshot);
        bots.forEach(bot -> {
            long botId = bot.getBotId();
            when(botContextFactory.create(bot, snapshot)).thenReturn(neutralContext(botId));
        });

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
        TickSnapshot snapshot = snapshot();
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

    @Test
    @DisplayName("MM 양쪽 호가는 post-only로 각각 제출하고 보류되어도 다른 쪽을 시도한다")
    void submitsBothMarketMakerSidesPostOnly() {
        BotConfig bot = bot(60L);
        when(bot.getStrategy()).thenReturn("MM");
        TickSnapshot snapshot = snapshot();
        BotContext context = new BotContext(
                60L, PLAYER_ID, 10_000L, List.of(10_000L), 10_000L, null,
                408_000_000L, 1_500L, 25,
                new ObjectMapper().readTree("{\"halfSpread\":0.006,\"quoteSize\":30,\"targetInventory\":1500,\"maxInventory\":3000,\"skewFactor\":0.02,\"maxAbsSkew\":0.02}"),
                276L, 50L, null, 7_500, 6_000, List.of());
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(context);

        engine.tick();

        verify(orderService).placePostOnlyOrder(60L,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 9_940L, 30L));
        verify(orderService).placePostOnlyOrder(60L,
                new OrderRequest(PLAYER_ID, OrderSide.SELL, 10_060L, 30L));
        verify(orderService, never()).placeOrder(anyLong(), any());
    }

    @Test
    @DisplayName("OFF 종목은 취소만 하고 평가하지 않는다")
    void skipsEvaluationForOffIntensityPlayer() {
        BotConfig bot = mock(BotConfig.class);
        Player player = mock(Player.class);
        when(bot.getBotId()).thenReturn(45L);
        when(bot.getPlayer()).thenReturn(player);
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getBotIntensity()).thenReturn(BotIntensity.OFF);
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);

        engine.tick();

        verify(orderService).cancelActiveOrders(45L, PLAYER_ID);
        verify(botContextFactory, never()).create(any(), any());
        verify(orderService, never()).placeOrder(anyLong(), any());
    }

    @Test
    @DisplayName("알 수 없는 전략 문자열이면 명확히 실패한다")
    void throwsForUnknownStrategy() {
        BotConfig bot = bot(46L);
        when(bot.getStrategy()).thenReturn("UNKNOWN");
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);

        assertThrows(IllegalStateException.class, engine::tick);
    }

    @Test
    @DisplayName("활성 봇이 없어도 스냅샷은 읽는다")
    void readsSnapshotEvenWithNoActiveBots() {
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of());
        when(botContextFactory.loadTickSnapshot(List.of())).thenReturn(snapshot);

        engine.tick();

        verify(botContextFactory).loadTickSnapshot(List.of());
        verifyNoInteractions(orderService);
    }

    @Test
    @DisplayName("LOW 종목은 결정론적으로 고른 틱에서만 평가한다")
    void skipsEvaluationOnUnsampledLowTick() {
        BotConfig bot = lowBot(51L);
        TickSnapshot snapshot = snapshot(51L, 10L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(reliefBuyContext(51L));
        when(marketConfigService.getLong("bot_low_tick_divisor")).thenReturn(2L);
        when(marketConfigService.getLong("bot_low_quantity_percent")).thenReturn(100L);

        engine.tick();
        engine.tick();

        // 두 틱을 돌아도 취소는 매 틱, 평가는 나눠떨어지는 틱에서만 한 번이다.
        verify(orderService, times(2)).cancelActiveOrders(51L, PLAYER_ID);
        verify(botContextFactory, times(1)).create(bot, snapshot);
    }

    @Test
    @DisplayName("LOW 종목의 주문 수량은 설정 배율만큼 줄어든다")
    void scalesDownOrderQuantityOnLowIntensity() {
        BotConfig bot = lowBot(52L);
        TickSnapshot snapshot = snapshot(52L, 10L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(reliefBuyContext(52L));
        when(marketConfigService.getLong("bot_low_tick_divisor")).thenReturn(1L);
        when(marketConfigService.getLong("bot_low_quantity_percent")).thenReturn(50L);

        engine.tick();

        // HIGH였다면 2주였던 주문이 50%로 줄어 1주가 된다.
        verify(orderService).placeOrder(
                52L,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 10_200L, 1L)
        );
    }

    @Test
    @DisplayName("LOW에서 재고가 0이 된 봇은 은퇴시키고 평가하지 않는다 (D43)")
    void retiresDrainedBotUnderLowIntensity() {
        BotConfig bot = lowBot(53L);
        TickSnapshot snapshot = snapshot(53L, 0L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);
        when(marketConfigService.getLong("bot_low_tick_divisor")).thenReturn(1L);
        when(marketConfigService.getLong("bot_low_quantity_percent")).thenReturn(100L);

        engine.tick();

        // 취소로 예약을 푼 뒤에만 은퇴 판정을 한다 — 순서가 뒤집히면 예약이 남은 채 은퇴한다.
        InOrder order = inOrder(orderService, bot, botConfigRepository);
        order.verify(orderService).cancelActiveOrders(53L, PLAYER_ID);
        order.verify(bot).retire(NOW);
        order.verify(botConfigRepository).save(bot);
        verify(botContextFactory, never()).create(any(), any());
    }

    @Test
    @DisplayName("HIGH에서 재고 0은 은퇴가 아니라 매수 재개 상태다 (S17)")
    void keepsDrainedBotActiveUnderHighIntensity() {
        BotConfig bot = bot(54L);
        TickSnapshot snapshot = snapshot(54L, 0L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot))).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(reliefBuyContext(54L));

        engine.tick();

        verify(bot, never()).retire(any());
        verify(botContextFactory).create(bot, snapshot);
    }

    @Test
    @DisplayName("한 봇의 취소 실패가 다음 봇의 순회를 막지 않는다")
    void isolatesCancelFailureFromOtherBots() {
        BotConfig first = bot(55L);
        BotConfig second = bot(56L);
        List<BotConfig> bots = List.of(first, second);
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(bots);
        when(botContextFactory.loadTickSnapshot(bots)).thenReturn(snapshot);
        when(botContextFactory.create(second, snapshot)).thenReturn(reliefBuyContext(56L));
        doThrow(new BusinessException(ErrorCode.PLAYER_NOT_FOUND))
                .when(orderService).cancelActiveOrders(55L, PLAYER_ID);

        engine.tick();

        // 취소가 실패한 봇은 이번 틱을 건너뛰고, 다음 봇은 정상 진행한다.
        verify(botContextFactory, never()).create(first, snapshot);
        verify(orderService).placeOrder(
                56L,
                new OrderRequest(PLAYER_ID, OrderSide.BUY, 10_200L, 2L)
        );
    }

    private BotConfig lowBot(long botId) {
        BotConfig bot = bot(botId);
        when(bot.getPlayer().getBotIntensity()).thenReturn(BotIntensity.LOW);
        return bot;
    }

    private TickSnapshot snapshot(long botId, long quantity) {
        return new TickSnapshot(
                NOW,
                Map.of(botId, new AssetSnapshot(1_000_000L, quantity)),
                Map.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.of(), 0);
    }

    private BotConfig bot(long botId) {
        BotConfig bot = mock(BotConfig.class);
        Player player = mock(Player.class);
        when(bot.getBotId()).thenReturn(botId);
        when(bot.getPlayer()).thenReturn(player);
        when(bot.getStrategy()).thenReturn("PANIC");
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getBotIntensity()).thenReturn(BotIntensity.HIGH);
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
                List.of(10_000L),
                10_000L,
                null,
                408_000_000L,
                40L,
                0,
                new ObjectMapper().readTree(
                        "{\"dumpRate\":0.05,\"dumpPortion\":0.5,\"buyPortion\":0.05}"),
                276L,
                50L,
                null,
                7_500,
                6_000,
                events
        );
    }

    private TickSnapshot snapshot() {
        return new TickSnapshot(
                NOW, Map.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.of(), 0);
    }
}
