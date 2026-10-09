package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.bot.domain.BotStrategyType;
import com.dfkef.footballstock.bot.service.BotDecisionService;
import com.dfkef.footballstock.bot.service.BotOrderService;

import com.dfkef.footballstock.bot.domain.BotObservationType;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.bot.dto.OrderIntent;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.dfkef.footballstock.bot.domain.*;
import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.bot.repository.*;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.*;
import com.dfkef.footballstock.market.repository.*;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

/** 입력·판단·접수·실제 정산·다음 판단을 연결한다. DB 트랜잭션 검증과는 별개다. */
class BotOrderLifecycleTest {
    private static final long BOT_ID = 10L;
    private static final long SELLER_ID = 20L;
    private static final long PLAYER_ID = 1L;
    private static final long EXTERNAL_PLAYER_ID = 306L;
    private static final long FIXTURE_ID = 900L;
    private static final Instant START = Instant.parse("2026-09-01T00:00:00Z");
    private final Clock clock = mock(Clock.class);
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final TradeRepository trades = mock(TradeRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final WalletRepository wallets = mock(WalletRepository.class);
    private final HoldingRepository holdings = mock(HoldingRepository.class);
    private final MarketConfigService config = mock(MarketConfigService.class);
    private final BotOrderSignalRepository signals = mock(BotOrderSignalRepository.class);
    private final PanicBotStateRepository states = mock(PanicBotStateRepository.class);
    private final BotInputObservationRepository observations = mock(BotInputObservationRepository.class);
    private final PlayerMatchEventRepository events = mock(PlayerMatchEventRepository.class);
    private final BotConfigRepository bots = mock(BotConfigRepository.class);
    private final MomentumBotStateRepository momentumStates = mock(MomentumBotStateRepository.class);
    private final ValueTradingCycleOrderRepository cycleOrders = mock(ValueTradingCycleOrderRepository.class);
    private final AccountTransactionService ledger = mock(AccountTransactionService.class);
    private final Map<Long, Order> orderRows = new LinkedHashMap<>();
    private final List<Trade> tradeRows = new ArrayList<>();
    private final List<BotOrderSignal> signalRows = new ArrayList<>();
    private final List<BotInputObservation> observationRows = new ArrayList<>();
    private final Map<PanicBotStateId, PanicBotState> stateRows = new HashMap<>();
    private final Wallet buyerWallet = Wallet.createEmpty(BOT_ID);
    private final Wallet sellerWallet = Wallet.createEmpty(SELLER_ID);
    private final Holding buyerHolding = Holding.createEmpty(BOT_ID, PLAYER_ID);
    private final Holding sellerHolding = Holding.createEmpty(SELLER_ID, PLAYER_ID);
    private final PanicStrategy strategy = new PanicStrategy();
    private BotConfig bot;
    private BotContextFactory factory;
    private BotInputLifecycle lifecycle;
    private BotOrderService service;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(START);
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getExternalPlayerId()).thenReturn(EXTERNAL_PLAYER_ID);
        when(player.getListingPrice()).thenReturn(10_000L);
        when(player.getStatus()).thenReturn(PlayerStatus.LISTED);
        when(player.getBotIntensity()).thenReturn(BotIntensity.HIGH);
        when(players.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));
        Member buyer = mock(Member.class);
        Member seller = mock(Member.class);
        when(buyer.getId()).thenReturn(BOT_ID);
        when(buyer.getRole()).thenReturn(Role.BOT);
        when(seller.getId()).thenReturn(SELLER_ID);
        when(seller.getRole()).thenReturn(Role.USER);
        when(members.getReferenceById(BOT_ID)).thenReturn(buyer);
        when(members.getReferenceById(SELLER_ID)).thenReturn(seller);
        bot = BotConfig.create(buyer, player, BotStrategyType.PANIC,
                "{\"latencySec\":0,\"dumpRate\":0.05,\"dumpPortion\":0.30,\"buyPortion\":0.08,"
                        + "\"signalManagementStartedAt\":\"2026-09-01T00:00:00Z\"}", START);
        ReflectionTestUtils.setField(bot, "botId", BOT_ID);
        when(bots.findById(BOT_ID)).thenReturn(Optional.of(bot));

        buyerWallet.deposit(930_000_000L);
        sellerHolding.addBought(7L, 70_000_000L);
        sellerHolding.reserve(7L);
        when(wallets.findById(BOT_ID)).thenReturn(Optional.of(buyerWallet));
        when(wallets.findWithLockByMemberId(BOT_ID)).thenReturn(Optional.of(buyerWallet));
        when(wallets.findWithLockByMemberId(SELLER_ID)).thenReturn(Optional.of(sellerWallet));
        when(wallets.findAllById(any())).thenReturn(List.of(buyerWallet));
        when(holdings.findById(new HoldingId(BOT_ID, PLAYER_ID))).thenReturn(Optional.of(buyerHolding));
        when(holdings.findWithLockByMemberIdAndPlayerId(BOT_ID, PLAYER_ID)).thenReturn(Optional.of(buyerHolding));
        when(holdings.findWithLockByMemberIdAndPlayerId(SELLER_ID, PLAYER_ID)).thenReturn(Optional.of(sellerHolding));
        when(holdings.findByMemberIdInAndPlayerIdIn(anyList(), anyList())).thenReturn(List.of(buyerHolding));
        when(config.getLong("fee_rate_bp")).thenReturn(25L);

        Order maker = Order.builder().member(seller).player(player).orderSide(OrderSide.SELL)
                .price(10_000L).quantity(7L).remainingQuantity(7L).status(OrderStatus.NEW)
                .feeRateSnapshotBp(25).createdAt(START).updatedAt(START).build();
        ReflectionTestUtils.setField(maker, "id", 100L);
        orderRows.put(100L, maker);
        when(orders.findBestCounterOrderForUpdate(eq(PLAYER_ID), eq("SELL"), anyLong()))
                .thenAnswer(call -> maker.getRemainingQuantity() > 0L ? Optional.of(maker) : Optional.empty());
        when(orders.save(any(Order.class))).thenAnswer(call -> {
            Order order = call.getArgument(0);
            ReflectionTestUtils.setField(order, "id", (long) orderRows.size() + 100L);
            orderRows.put(order.getId(), order);
            return order;
        });
        when(orders.findById(anyLong())).thenAnswer(call -> Optional.ofNullable(orderRows.get(call.getArgument(0))));
        when(orders.findWithLockByIdInOrderByMemberIdAscCreatedAtAscIdAsc(anyList()))
                .thenAnswer(call -> {
                    List<Long> orderIds = call.getArgument(0);
                    return orderIds.stream().map(orderRows::get).filter(java.util.Objects::nonNull).toList();
                });
        when(orders.findWithLockById(anyLong())).thenAnswer(call -> Optional.ofNullable(orderRows.get(call.getArgument(0))));
        when(trades.save(any(Trade.class))).thenAnswer(call -> {
            Trade trade = call.getArgument(0);
            ReflectionTestUtils.setField(trade, "id", (long) tradeRows.size() + 1L);
            tradeRows.add(trade);
            return trade;
        });
        when(trades.findAll()).thenAnswer(call -> List.copyOf(tradeRows));
        when(trades.findTopByPlayerIdOrderByIdDesc(PLAYER_ID)).thenAnswer(call ->
                tradeRows.isEmpty() ? Optional.empty() : Optional.of(tradeRows.getLast()));
        when(trades.findAllByBuyOrderId(anyLong())).thenAnswer(call -> tradeRows.stream()
                .filter(trade -> trade.getBuyOrderId().equals(call.getArgument(0))).toList());
        when(signals.findByBotIdAndPlayerIdOrderByIdAsc(BOT_ID, PLAYER_ID)).thenAnswer(call -> List.copyOf(signalRows));
        when(signals.findByBotIdAndSignalKey(eq(BOT_ID), anyString())).thenAnswer(call -> signalRows.stream()
                .filter(signal -> signal.getSignalKey().equals(call.getArgument(1))).findFirst());
        when(signals.findWithLockById(anyLong())).thenAnswer(call -> signalRows.stream()
                .filter(signal -> signal.getId().equals(call.getArgument(0))).findFirst());
        when(signals.save(any(BotOrderSignal.class))).thenAnswer(call -> {
            BotOrderSignal signal = call.getArgument(0);
            ReflectionTestUtils.setField(signal, "id", (long) signalRows.size() + 1L);
            signalRows.add(signal);
            return signal;
        });
        when(states.findById(any(PanicBotStateId.class))).thenAnswer(call -> Optional.ofNullable(stateRows.get(call.getArgument(0))));
        when(states.findByBotIdOrderByUpdatedAtAsc(BOT_ID)).thenAnswer(call -> List.copyOf(stateRows.values()));
        when(states.save(any(PanicBotState.class))).thenAnswer(call -> {
            PanicBotState state = call.getArgument(0);
            stateRows.put(new PanicBotStateId(state.getBotId(), state.getFixtureId()), state);
            return state;
        });
        when(observations.findByBotId(BOT_ID)).thenAnswer(call -> List.copyOf(observationRows));
        when(observations.save(any(BotInputObservation.class))).thenAnswer(call -> {
            BotInputObservation observation = call.getArgument(0);
            observationRows.add(observation);
            return observation;
        });

        ObjectMapper mapper = new ObjectMapper();
        lifecycle = new BotInputLifecycle(observations, clock);
        factory = new BotContextFactory(
                events,
                mock(DividendPayoutRepository.class),
                trades,
                holdings,
                wallets,
                config,
                new BotExpectationCalculator(),
                mapper,
                lifecycle,
                signals,
                momentumStates,
                states,
                observations,
                orders,
                mock(PriceCandleRepository.class));
        lifecycle.initialize();
        TradeSettler settler = new TradeSettler(wallets, holdings, ledger, mock(MarketMakerStateRepository.class),
                mock(ValueTradingCycleRepository.class), cycleOrders);
        MatchingEngine matching = new MatchingEngine(orders, trades, settler, clock);
        OrderExecutor executor = new OrderExecutor(orders, trades, members, wallets, holdings, config,
                matching, new OrderValidator(), clock);
        OrderService orderService = new OrderService(players, orders, wallets, holdings, executor, clock,
                mock(org.springframework.context.ApplicationEventPublisher.class));
        service = new BotOrderService(
                players, orders, wallets, holdings, orderService, cycleOrders,
                mock(MarketMakerStrategy.class), clock, signals,
                new BotDecisionService(momentumStates, states, observations, signals, mapper),
                bots, factory, lifecycle, mapper);
    }

    @Test
    void partialOrderSurvivesIdleTicksAndOldWatermarkCancelsOnlyRemainder() {
        // 첫 6.0은 기준만 설정하고, 8.0에서 실제 20주 주문을 내어 7주를 정산한다.
        assertTrue(observe(6000, "first", START.plusSeconds(60)).isEmpty());
        List<Long> pending = observe(8000, "good", START.plusSeconds(180));
        assertEquals(1, pending.size());
        service.submitBotSignal(BOT_ID, PLAYER_ID, pending.getFirst(), strategy);
        BotOrderSignal signal = signalRows.getFirst();
        Order buy = orderRows.get(signal.getOrderId());
        assertEquals(20L, buy.getQuantity());
        assertEquals(13L, buy.getRemainingQuantity());
        assertEquals(OrderStatus.PARTIALLY_FILLED, buy.getStatus());
        assertEquals(7L, buyerHolding.getQuantity());
        assertEquals(69_825_000L, sellerWallet.getBalance());
        assertEquals(132_931_500L, buyerWallet.getLockedBalance());
        Instant createdAt = buy.getCreatedAt();

        // 10초·60초·5분·2시간 뒤 새 입력이 없으면 ID·가격·최초 시각·예약·잔량이 그대로다.
        for (long elapsed : List.of(10L, 60L, 300L, 7200L)) {
            when(clock.instant()).thenReturn(createdAt.plusSeconds(elapsed));
            assertTrue(service.evaluateBotDecision(bot, factory.loadTickSnapshot(List.of(bot), clock.instant()), strategy, true, 100L).isEmpty());
            assertSame(buy, orderRows.get(signal.getOrderId()));
            assertEquals(createdAt, buy.getCreatedAt());
            assertEquals(10_200L, buy.getPrice());
            assertEquals(13L, buy.getRemainingQuantity());
            assertEquals(132_931_500L, buyerWallet.getLockedBalance());
        }

        // 이미 쓴 6.0 계단이라 새 매도는 없지만, 매수 근거는 사라져 13주 예약만 환급한다.
        assertTrue(observe(6000, "bad-again", createdAt.plusSeconds(7300)).isEmpty());
        assertEquals(OrderStatus.CANCELLED, buy.getStatus());
        assertEquals(BotOrderSignalStatus.INVALIDATED, signal.getStatus());
        assertEquals(0L, buyerWallet.getLockedBalance());
        assertEquals(7L, buyerHolding.getQuantity());
        assertEquals(1, tradeRows.size());
        assertEquals(1, signalRows.size());
        PanicBotState state = stateRows.get(new PanicBotStateId(BOT_ID, FIXTURE_ID));
        assertEquals(8000, state.getBuyRatingUpperBoundMilli());
        assertEquals(6000, state.getSellRatingLowerBoundMilli());
        verify(ledger).record(eq(1L), anyList());

        // 더 낮은 새 계단 10개 × 2%는 남은 7주 중 1주를 실제 매도 주문에 예약한다.
        List<Long> sellPending = observe(5000, "lower", createdAt.plusSeconds(7500));
        assertEquals(1, sellPending.size());
        service.submitBotSignal(BOT_ID, PLAYER_ID, sellPending.getFirst(), strategy);
        BotOrderSignal sellSignal = signalRows.getLast();
        Order sell = orderRows.get(sellSignal.getOrderId());
        assertEquals(OrderSide.SELL, sell.getSide());
        assertEquals(9_800L, sell.getPrice());
        assertEquals(1L, sell.getQuantity());
        assertEquals(1L, sell.getRemainingQuantity());
        assertEquals(OrderStatus.NEW, sell.getStatus());
        assertEquals(BotOrderSignalStatus.PLACED, sellSignal.getStatus());
        assertEquals(6L, buyerHolding.getQuantity());
        assertEquals(1L, buyerHolding.getLockedQuantity());
        assertEquals(0L, buyerWallet.getLockedBalance());
        assertEquals(1, tradeRows.size());
        assertEquals(2, signalRows.size());
        assertEquals(4, observationRows.size());
        assertEquals(5000, stateRows.get(new PanicBotStateId(BOT_ID, FIXTURE_ID)).getSellRatingLowerBoundMilli());
    }

    @Test
    void neutralRatingKeepsEventBasedPartialOrderAndItsReservation() {
        // 이벤트 매수 7주 중 3주만 체결할 실제 상대 주문을 준비한다.
        Order maker = orderRows.get(100L);
        ReflectionTestUtils.setField(maker, "quantity", 3L);
        ReflectionTestUtils.setField(maker, "remainingQuantity", 3L);
        sellerHolding.releaseReserved(4L);
        assertTrue(observe(6800, "baseline", START.plusSeconds(60)).isEmpty());

        com.dfkef.footballstock.feed.domain.Fixture fixture = mock(com.dfkef.footballstock.feed.domain.Fixture.class);
        when(fixture.getId()).thenReturn(FIXTURE_ID);
        var goal = com.dfkef.footballstock.feed.domain.PlayerMatchEvent.builder()
                .provider("API_FOOTBALL").externalEventId("goal-1").fixture(fixture)
                .player(bot.getPlayer()).externalPlayerId(EXTERNAL_PLAYER_ID).externalTeamId(50L)
                .eventType(com.dfkef.footballstock.feed.domain.EventType.GOAL).minute(10).version(1)
                .receivedAt(START.plusSeconds(180)).build();
        ReflectionTestUtils.setField(goal, "id", 501L);
        when(events.findAll()).thenReturn(List.of(goal));
        List<Long> pending = observe(6800, "goal-rating", START.plusSeconds(180));
        assertEquals(1, pending.size());
        service.submitBotSignal(BOT_ID, PLAYER_ID, pending.getFirst(), strategy);
        BotOrderSignal signal = signalRows.getFirst();
        Order buy = orderRows.get(signal.getOrderId());
        assertEquals("PANIC:EVENT:501", signal.getSignalKey());
        assertEquals(7L, buy.getQuantity());
        assertEquals(4L, buy.getRemainingQuantity());
        assertEquals(OrderStatus.PARTIALLY_FILLED, buy.getStatus());
        assertEquals(3L, buyerHolding.getQuantity());
        assertEquals(29_925_000L, sellerWallet.getBalance());
        assertEquals(40_902_000L, buyerWallet.getLockedBalance());
        long availableCash = buyerWallet.getBalance();
        Instant createdAt = buy.getCreatedAt();

        // 새 중립 평점은 평점 근거 주문만 끝낼 수 있다. 유효한 골 근거는 유지한다.
        assertTrue(observe(6900, "neutral", START.plusSeconds(360)).isEmpty());
        assertSame(buy, orderRows.get(signal.getOrderId()));
        assertEquals(createdAt, buy.getCreatedAt());
        assertEquals(OrderStatus.PARTIALLY_FILLED, buy.getStatus());
        assertEquals(4L, buy.getRemainingQuantity());
        assertEquals(BotOrderSignalStatus.PLACED, signal.getStatus());
        assertEquals(availableCash, buyerWallet.getBalance());
        assertEquals(40_902_000L, buyerWallet.getLockedBalance());
        assertEquals(3L, buyerHolding.getQuantity());
        assertEquals(0L, buyerHolding.getLockedQuantity());
        assertEquals(1, signalRows.size());
        assertEquals(1, tradeRows.size());
        assertEquals(1L, observationRows.stream().filter(row -> row.getInputKind() == BotObservationType.EVENT).count());
        assertEquals(4, observationRows.size());
    }

    @Test
    void singleBotSubmissionCannotDiscardFtInputsStillUnseenByAnotherBot() {
        assertTrue(observe(6000, "first", START.plusSeconds(60)).isEmpty());
        List<Long> pending = observe(8000, "good", START.plusSeconds(180));
        BotConfig slower = mock(BotConfig.class);
        when(slower.getBotId()).thenReturn(30L);
        when(slower.getStrategy()).thenReturn(BotStrategyType.PANIC);
        when(slower.getPlayer()).thenReturn(bot.getPlayer());
        when(slower.getParams()).thenReturn("{\"latencySec\":600}");
        Wallet slowerWallet = Wallet.createEmpty(30L);
        slowerWallet.deposit(1_000_000L);
        when(wallets.findAllById(any())).thenReturn(List.of(buyerWallet, slowerWallet));
        when(observations.existsByBotIdAndInputKindAndInputKey(anyLong(), any(BotObservationType.class), anyString()))
                .thenAnswer(call -> observationRows.stream().anyMatch(row -> row.getBotId() == (long) call.getArgument(0)
                        && row.getInputKind().equals(call.getArgument(1)) && row.getInputKey().equals(call.getArgument(2))));

        lifecycle.markFixtureClosing(FIXTURE_ID, START.plusSeconds(300));
        when(clock.instant()).thenReturn(START.plusSeconds(900));
        lifecycle.clearExpiredClosingFixtures(clock.instant(), List.of(bot, slower));
        assertEquals(2, factory.loadTickSnapshot(List.of(bot, slower), clock.instant()).ratingMap().size());

        // 한 봇만 재검증하는 접수 경로는 다른 봇의 미관측 FT 입력을 정리할 권한이 없다.
        service.submitBotSignal(BOT_ID, PLAYER_ID, pending.getFirst(), strategy);

        lifecycle.clearExpiredClosingFixtures(clock.instant(), List.of(bot, slower));
        assertEquals(2, factory.loadTickSnapshot(List.of(bot, slower), clock.instant()).ratingMap().size());
    }

    private List<Long> observe(int ratingMilli, String snapshotId, Instant receivedAt) {
        lifecycle.updateRating(FIXTURE_ID, EXTERNAL_PLAYER_ID, 50L, ratingMilli, snapshotId, receivedAt);
        when(clock.instant()).thenReturn(receivedAt.plusSeconds(120));
        return service.evaluateBotDecision(bot, factory.loadTickSnapshot(List.of(bot), clock.instant()), strategy, true, 100L);
    }

    @Test
    void sufficientDepthChoosesLastRequiredPriceWithoutIncreasingRatingQuantity() {
        // 같은 20주 판단에 충분한 실제 매도가 있으면, 102% 상한 대신 필요한 가격을 고정한다.
        Order maker = orderRows.get(100L);
        ReflectionTestUtils.setField(maker, "quantity", 30L);
        ReflectionTestUtils.setField(maker, "remainingQuantity", 30L);
        sellerHolding.addBought(23L, 230_000_000L);
        sellerHolding.reserve(23L);
        List<OrderRepository.OrderBookLevel> depth = List.of(priceLevel("SELL", 10_000L, 30L));
        when(orders.findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 10_200L)).thenReturn(depth);

        assertTrue(observe(6000, "first", START.plusSeconds(60)).isEmpty());
        List<Long> pending = observe(8000, "good", START.plusSeconds(180));
        assertEquals(10_000L, signalRows.getFirst().getPricePt());
        assertEquals(20L, signalRows.getFirst().getQuantity());

        service.submitBotSignal(BOT_ID, PLAYER_ID, pending.getFirst(), strategy);
        Order buy = orderRows.get(signalRows.getFirst().getOrderId());
        assertEquals(10_000L, buy.getPrice());
        assertEquals(20L, buy.getQuantity());
        assertEquals(OrderStatus.FILLED, buy.getStatus());
        assertEquals(20L, buyerHolding.getQuantity());
        assertEquals(0L, buyerWallet.getLockedBalance());
    }

    @Test
    void vanishedDepthCannotRepriceCommittedIntentAndRemainderKeepsItsIdentity() {
        List<OrderRepository.OrderBookLevel> depth = List.of(priceLevel("SELL", 10_000L, 30L));
        when(orders.findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 10_200L)).thenReturn(depth);
        assertTrue(observe(6000, "first", START.plusSeconds(60)).isEmpty());
        List<Long> pending = observe(8000, "good", START.plusSeconds(180));
        assertEquals(10_000L, signalRows.getFirst().getPricePt());

        // 의도 확정 뒤에는 7주만 남아도 원래 10,200pt 상한으로 가격을 다시 올리지 않는다.
        service.submitBotSignal(BOT_ID, PLAYER_ID, pending.getFirst(), strategy);
        Order buy = orderRows.get(signalRows.getFirst().getOrderId());
        assertEquals(13L, buy.getRemainingQuantity());
        assertEquals(130_325_000L, buyerWallet.getLockedBalance());
        Instant createdAt = buy.getCreatedAt();
        when(clock.instant()).thenReturn(createdAt.plusSeconds(3600));
        assertTrue(service.evaluateBotDecision(bot, factory.loadTickSnapshot(List.of(bot), clock.instant()),
                strategy, true, 100L).isEmpty());
        assertSame(buy, orderRows.get(signalRows.getFirst().getOrderId()));
        assertEquals(createdAt, buy.getCreatedAt());
        assertEquals(10_000L, buy.getPrice());
        verify(orders, times(1)).findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 10_200L);
    }

    @Test
    void lowScalingPrecedesDepthAndIsNotAppliedAgainOnSubmission() {
        List<OrderRepository.OrderBookLevel> depth = List.of(priceLevel("SELL", 10_000L, 10L));
        when(orders.findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 10_200L)).thenReturn(depth);
        Signal proposed = new Signal("momentum:low",
                        new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 20L),
                        210_000_000L, null, null, BotOrderSignalStatus.PENDING, null);
        Decision decision = new Decision(List.of(proposed.intent()), List.of(),
                        null, null, List.of(proposed), List.of());

        List<Long> pending = service.applyBotDecision(BOT_ID, PLAYER_ID, BotStrategyType.MOMENTUM, decision, 50L);
        BotOrderSignal signal = signalRows.getFirst();
        assertEquals(10_000L, signal.getPricePt());
        assertEquals(10L, signal.getQuantity());
        assertEquals(105_000_000L, signal.getBudgetUnit());
        service.submitBotSignal(BOT_ID, PLAYER_ID, pending.getFirst());
        Order buy = orderRows.get(signal.getOrderId());
        assertEquals(10L, buy.getQuantity());
        assertEquals(3L, buy.getRemainingQuantity());
        assertEquals(30_075_000L, buyerWallet.getLockedBalance());
    }

    @Test
    void zeroAfterLowScalingCannotBecomeOneShareBecauseTheBookIsCheap() {
        Signal proposed = new Signal("momentum:zero",
                        new OrderIntent(PLAYER_ID, OrderSide.BUY, 10_200L, 1L),
                        20_000_000L, null, null, BotOrderSignalStatus.PENDING, null);
        Decision decision = new Decision(List.of(proposed.intent()), List.of(),
                        null, null, List.of(proposed), List.of());

        assertTrue(service.applyBotDecision(BOT_ID, PLAYER_ID, BotStrategyType.MOMENTUM, decision, 50L).isEmpty());
        assertEquals(BotOrderSignalStatus.SKIPPED, signalRows.getFirst().getStatus());
        assertEquals(BotDecisionReason.ZERO_QUANTITY, signalRows.getFirst().getEndReason());
        assertEquals(0L, signalRows.getFirst().getQuantity());
        verify(orders, never()).findOppositePriceLevels(anyLong(), anyLong(), anyString(), anyLong());
        assertEquals(0L, buyerWallet.getLockedBalance());
    }

    @Test
    void failedDepthLookupLeavesInputAvailableForTheNextSuccessfulDecision() {
        assertTrue(observe(6000, "first", START.plusSeconds(60)).isEmpty());
        int observedBefore = observationRows.size();
        when(orders.findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 10_200L))
                .thenThrow(new IllegalStateException("order book unavailable"));

        assertThrows(IllegalStateException.class, () -> observe(8000, "good", START.plusSeconds(180)));
        assertTrue(signalRows.isEmpty());
        assertEquals(observedBefore, observationRows.size());
        assertEquals(6000, stateRows.get(new PanicBotStateId(BOT_ID, FIXTURE_ID)).getBuyRatingUpperBoundMilli());

        List<OrderRepository.OrderBookLevel> depth = List.of(priceLevel("SELL", 10_000L, 30L));
        doReturn(depth).when(orders).findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 10_200L);
        assertEquals(1, observe(8000, "good", START.plusSeconds(180)).size());
        assertEquals(10_000L, signalRows.getFirst().getPricePt());
        assertEquals(20L, signalRows.getFirst().getQuantity());
    }

    private OrderRepository.OrderBookLevel priceLevel(String side, long price, long quantity) {
        OrderRepository.OrderBookLevel level = mock(OrderRepository.OrderBookLevel.class);
        when(level.getSide()).thenReturn(side);
        when(level.getPrice()).thenReturn(price);
        when(level.getQuantity()).thenReturn(quantity);
        return level;
    }
}
