package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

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
import com.dfkef.footballstock.bot.service.BotOrderService;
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
    private final BotOrderService botOrderService = mock(BotOrderService.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private final BotEngine engine = new BotEngine(
            botConfigRepository,
            botContextFactory,
            mock(BotInputLifecycle.class),
            orderService,
            botOrderService,
            marketConfigService,
            new ValueInvestorStrategy(new FairValueCalculator()),
            new MomentumStrategy(),
            new PanicStrategy(),
            new MarketMakerStrategy(),
            mock(MarketMakerStateRepository.class),
            mock(ValueTradingCycleService.class),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    @DisplayName("패닉의 새 판단이 없으면 여러 틱이 지나도 기존 주문을 취소하지 않는다")
    void preservesOrdersWhenPanicHasNoNewInput() {
        BotConfig bot = bot(44L);
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(neutralContext(44L));

        engine.tick();
        engine.tick();
        engine.tick();

        verify(botOrderService, never()).cancelActiveOrders(44L, PLAYER_ID);
        verify(orderService, never()).placeOrder(anyLong(), any());
    }

    @Test
    @DisplayName("패닉의 새 사건 주문은 기존 주문을 일괄 취소하지 않고 제출한다")
    void evaluatesAndSubmitsWithoutReplacingExistingOrders() {
        BotConfig bot = bot(44L);
        TickSnapshot snapshot = snapshot();
        BotContext context = reliefBuyContext(44L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(context);
        when(botOrderService.evaluateBotDecision(org.mockito.ArgumentMatchers.eq(bot),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.eq(100L)))
                .thenReturn(List.of(71L));

        engine.tick();

        InOrder order = inOrder(orderService, botOrderService);
        order.verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(bot),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.eq(100L));
        order.verify(botOrderService).submitBotSignal(org.mockito.ArgumentMatchers.eq(44L),
                org.mockito.ArgumentMatchers.eq(PLAYER_ID), org.mockito.ArgumentMatchers.eq(71L), any(PanicStrategy.class));
        verify(botOrderService, never()).cancelActiveOrders(44L, PLAYER_ID);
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
        when(botContextFactory.loadTickSnapshot(bots, NOW)).thenReturn(snapshot);
        bots.forEach(bot -> {
            long botId = bot.getBotId();
            when(botContextFactory.create(bot, snapshot)).thenReturn(neutralContext(botId));
        });

        engine.tick();
        engine.tick();

        InOrder order = inOrder(orderService, botOrderService);
        for (BotConfig current : List.of(first, second, third, second, third, first)) {
            order.verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(current),
                    org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                    org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.eq(100L));
        }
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
        when(botContextFactory.loadTickSnapshot(bots, NOW)).thenReturn(snapshot);
        when(botContextFactory.create(first, snapshot)).thenReturn(reliefBuyContext(41L));
        when(botContextFactory.create(second, snapshot)).thenReturn(reliefBuyContext(42L));
        when(botOrderService.evaluateBotDecision(any(), any(), any(), org.mockito.ArgumentMatchers.anyBoolean(), anyLong()))
                .thenReturn(List.of(71L));
        doThrow(new BusinessException(ErrorCode.INSUFFICIENT_BALANCE))
                .when(botOrderService).submitBotSignal(org.mockito.ArgumentMatchers.eq(41L),
                        org.mockito.ArgumentMatchers.eq(PLAYER_ID), org.mockito.ArgumentMatchers.eq(71L), any(PanicStrategy.class));

        engine.tick();

        verify(botOrderService).submitBotSignal(org.mockito.ArgumentMatchers.eq(42L),
                org.mockito.ArgumentMatchers.eq(PLAYER_ID), org.mockito.ArgumentMatchers.eq(71L), any(PanicStrategy.class));
    }

    @Test
    @DisplayName("MM 양쪽 호가는 post-only로 각각 제출하고 보류되어도 다른 쪽을 시도한다")
    void submitsBothMarketMakerSidesPostOnly() {
        BotConfig bot = bot(60L);
        when(bot.getStrategy()).thenReturn(BotStrategyType.MM);
        TickSnapshot snapshot = snapshot();
        BotContext context = new BotContext(
                60L, PLAYER_ID, 10_000L, List.of(10_000L), 10_000L, null,
                408_000_000L, 1_500L, 25,
                new ObjectMapper().readTree("{\"halfSpread\":0.006,\"quoteSize\":30,\"targetInventory\":1500,\"maxInventory\":3000,\"skewFactor\":0.02,\"maxAbsSkew\":0.02}"),
                276L, 50L, null, 7_500, 6_000, List.of(), null, null);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);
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
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);

        engine.tick();

        verify(botOrderService).cancelActiveOrders(45L, PLAYER_ID);
        verify(botContextFactory, never()).create(any(), any());
        verify(orderService, never()).placeOrder(anyLong(), any());
    }

    @Test
    @DisplayName("활성 봇이 없어도 스냅샷은 읽는다")
    void readsSnapshotEvenWithNoActiveBots() {
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of());
        when(botContextFactory.loadTickSnapshot(List.of(), NOW)).thenReturn(snapshot);

        engine.tick();

        verify(botContextFactory).loadTickSnapshot(List.of(), NOW);
        verifyNoInteractions(orderService, botOrderService);
    }

    @Test
    @DisplayName("LOW 종목은 결정론적으로 고른 틱에서만 평가한다")
    void skipsEvaluationOnUnsampledLowTick() {
        BotConfig bot = lowBot(51L);
        TickSnapshot snapshot = snapshot(51L, 10L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(reliefBuyContext(51L));
        when(marketConfigService.getLong("bot_low_tick_divisor")).thenReturn(2L);
        when(marketConfigService.getLong("bot_low_quantity_percent")).thenReturn(100L);

        engine.tick();
        engine.tick();

        // 비참여 틱에도 기존 주문을 일괄 취소하지 않는다.
        verify(botOrderService, never()).cancelActiveOrders(51L, PLAYER_ID);
        verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(bot),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(false), org.mockito.ArgumentMatchers.eq(100L));
        verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(bot),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.eq(100L));
    }

    @Test
    @DisplayName("LOW 종목의 주문 수량은 설정 배율만큼 줄어든다")
    void scalesDownOrderQuantityOnLowIntensity() {
        BotConfig bot = lowBot(52L);
        TickSnapshot snapshot = snapshot(52L, 10L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(reliefBuyContext(52L));
        when(marketConfigService.getLong("bot_low_tick_divisor")).thenReturn(1L);
        when(marketConfigService.getLong("bot_low_quantity_percent")).thenReturn(50L);

        engine.tick();

        // 배율은 의도 최초 저장 때만 적용하도록 주문 서비스에 넘긴다.
        verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(bot),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.eq(50L));
    }

    @Test
    @DisplayName("LOW에서 재고가 0이 된 봇은 은퇴시키고 평가하지 않는다 (D43)")
    void retiresDrainedBotUnderLowIntensity() {
        BotConfig bot = lowBot(53L);
        TickSnapshot snapshot = snapshot(53L, 0L);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(List.of(bot));
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);
        when(marketConfigService.getLong("bot_low_tick_divisor")).thenReturn(1L);
        when(marketConfigService.getLong("bot_low_quantity_percent")).thenReturn(100L);

        engine.tick();

        // 취소로 예약을 푼 뒤에만 은퇴 판정을 한다 — 순서가 뒤집히면 예약이 남은 채 은퇴한다.
        InOrder order = inOrder(orderService, botOrderService, bot, botConfigRepository);
        order.verify(botOrderService).cancelActiveOrders(53L, PLAYER_ID);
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
        when(botContextFactory.loadTickSnapshot(List.of(bot), NOW)).thenReturn(snapshot);
        when(botContextFactory.create(bot, snapshot)).thenReturn(reliefBuyContext(54L));

        engine.tick();

        verify(bot, never()).retire(any());
        verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(bot),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.eq(100L));
    }

    @Test
    @DisplayName("한 봇의 Context 생성 실패가 다음 봇의 순회를 막지 않는다")
    void isolatesContextFailureFromOtherBots() {
        BotConfig first = bot(55L);
        BotConfig second = bot(56L);
        List<BotConfig> bots = List.of(first, second);
        TickSnapshot snapshot = snapshot();
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE))
                .thenReturn(bots);
        when(botContextFactory.loadTickSnapshot(bots, NOW)).thenReturn(snapshot);
        when(botContextFactory.create(second, snapshot)).thenReturn(reliefBuyContext(56L));
        when(botOrderService.evaluateBotDecision(org.mockito.ArgumentMatchers.eq(first), any(), any(),
                org.mockito.ArgumentMatchers.anyBoolean(), anyLong()))
                .thenThrow(new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        engine.tick();

        // 판단 입력이 실패한 봇만 건너뛰고, 다음 봇은 정상 진행한다.
        verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(second),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.eq(100L));
    }

    @Test
    void retirementCancellationFailureDoesNotRetireOrStopOtherBots() {
        BotConfig drained = lowBot(61L);
        BotConfig next = bot(62L);
        List<BotConfig> bots = List.of(drained, next);
        TickSnapshot snapshot = new TickSnapshot(NOW,
                Map.of(61L, new AssetSnapshot(1_000_000L, 0L), 62L, new AssetSnapshot(1_000_000L, 10L)),
                Map.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.of(), 0);
        when(botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE)).thenReturn(bots);
        when(botContextFactory.loadTickSnapshot(bots, NOW)).thenReturn(snapshot);
        org.mockito.Mockito.doThrow(new IllegalStateException("cancellation failed"))
                .when(botOrderService).cancelActiveOrders(61L, PLAYER_ID);

        org.junit.jupiter.api.Assertions.assertDoesNotThrow(engine::tick);

        verify(drained, never()).retire(any());
        verify(botConfigRepository, never()).save(drained);
        verify(botOrderService).evaluateBotDecision(org.mockito.ArgumentMatchers.eq(next),
                org.mockito.ArgumentMatchers.eq(snapshot), any(PanicStrategy.class),
                org.mockito.ArgumentMatchers.eq(true), anyLong());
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
        when(bot.getStrategy()).thenReturn(BotStrategyType.PANIC);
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
        , null, null);
    }

    private TickSnapshot snapshot() {
        return new TickSnapshot(
                NOW, Map.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.of(), 0);
    }
}
