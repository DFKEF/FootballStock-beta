package com.dfkef.footballstock.bot.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.dfkef.footballstock.bot.domain.*;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import com.dfkef.footballstock.bot.repository.*;
import com.dfkef.footballstock.bot.strategy.*;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.*;
import com.dfkef.footballstock.market.repository.*;
import com.dfkef.footballstock.market.service.*;
import com.dfkef.footballstock.player.domain.*;
import com.dfkef.footballstock.player.repository.*;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import com.dfkef.footballstock.user.domain.*;
import com.dfkef.footballstock.user.repository.*;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

/** 실제 회차 판단·공통 접수·매칭·정산·다음 틱을 연결한다. DB 락 검증과는 별개다. */
class ValueTradingCyclePriceTest {
    private static final long BOT_ID = 10L;
    private static final long OTHER_ID = 20L;
    private static final long PLAYER_ID = 1L;
    private static final Instant START = Instant.parse("2026-09-01T00:00:00Z");
    private final PlayerRepository players = mock(PlayerRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final TradeRepository trades = mock(TradeRepository.class);
    private final WalletRepository wallets = mock(WalletRepository.class);
    private final HoldingRepository holdings = mock(HoldingRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final ValueBotStateRepository states = mock(ValueBotStateRepository.class);
    private final ValueTradingCycleRepository cycles = mock(ValueTradingCycleRepository.class);
    private final ValueTradingCycleOrderRepository links = mock(ValueTradingCycleOrderRepository.class);
    private final MarketConfigService config = mock(MarketConfigService.class);
    private final Clock clock = mock(Clock.class);
    private final List<Order> orderRows = new ArrayList<>();
    private final List<Trade> tradeRows = new ArrayList<>();
    private final List<ValueTradingCycle> cycleRows = new ArrayList<>();
    private final Map<Long, ValueTradingCycleOrder> linkRows = new HashMap<>();
    private final Wallet botWallet = Wallet.createEmpty(BOT_ID);
    private final Wallet otherWallet = Wallet.createEmpty(OTHER_ID);
    private final Holding botHolding = Holding.createEmpty(BOT_ID, PLAYER_ID);
    private final Holding otherHolding = Holding.createEmpty(OTHER_ID, PLAYER_ID);
    private final Player player = mock(Player.class);
    private final Member botMember = mock(Member.class);
    private final Member otherMember = mock(Member.class);
    private final Forecast forecast = new Forecast(true, 1_000_000L, 1L, 1L, 4500L, 0, null);
    private ValueBotState state;
    private BotConfig bot;
    private ValueTradingCycleService service;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(START);
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getStatus()).thenReturn(PlayerStatus.LISTED);
        when(player.getBotIntensity()).thenReturn(BotIntensity.HIGH);
        when(player.getListingPrice()).thenReturn(5000L);
        when(players.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));
        when(botMember.getId()).thenReturn(BOT_ID);
        when(botMember.getRole()).thenReturn(Role.BOT);
        when(otherMember.getId()).thenReturn(OTHER_ID);
        when(otherMember.getRole()).thenReturn(Role.USER);
        when(members.getReferenceById(BOT_ID)).thenReturn(botMember);
        bot = BotConfig.create(botMember, player, BotStrategyType.VALUE, "{}", START);
        ReflectionTestUtils.setField(bot, "botId", BOT_ID);
        // 10% 예산으로 4,050pt·25bp 수수료를 포함한 10주를 확정한다.
        botWallet.deposit(406_012_500L);
        otherWallet.deposit(1_000_000_000L);
        when(config.getLong("fee_rate_bp")).thenReturn(25L);
        when(wallets.findWithLockByMemberId(BOT_ID)).thenReturn(Optional.of(botWallet));
        when(wallets.findWithLockByMemberId(OTHER_ID)).thenReturn(Optional.of(otherWallet));
        when(holdings.findWithLockByMemberIdAndPlayerId(BOT_ID, PLAYER_ID)).thenReturn(Optional.of(botHolding));
        when(holdings.findWithLockByMemberIdAndPlayerId(OTHER_ID, PLAYER_ID)).thenReturn(Optional.of(otherHolding));
        when(states.findById(BOT_ID)).thenAnswer(call -> Optional.ofNullable(state));
        when(states.save(any(ValueBotState.class))).thenAnswer(call -> state = call.getArgument(0));
        when(cycles.findByBotIdAndPlayerIdAndStatusInOrderByIdAsc(eq(BOT_ID), eq(PLAYER_ID), anyList()))
                .thenAnswer(call -> cycleRows.stream().filter(cycle -> cycle.getStatus() != ValueCycleStatus.CLOSED).toList());
        when(cycles.save(any(ValueTradingCycle.class))).thenAnswer(call -> {
            ValueTradingCycle cycle = call.getArgument(0);
            ReflectionTestUtils.setField(cycle, "id", (long) cycleRows.size() + 1L);
            cycleRows.add(cycle);
            return cycle;
        });
        when(cycles.findById(anyLong())).thenAnswer(call -> cycleRows.stream()
                .filter(cycle -> cycle.getId().equals(call.getArgument(0))).findFirst());
        when(links.findById(anyLong())).thenAnswer(call -> Optional.ofNullable(linkRows.get(call.getArgument(0))));
        when(links.save(any(ValueTradingCycleOrder.class))).thenAnswer(call -> {
            ValueTradingCycleOrder link = call.getArgument(0);
            linkRows.put(link.getOrderId(), link);
            return link;
        });
        when(orders.save(any(Order.class))).thenAnswer(call -> {
            Order order = call.getArgument(0);
            ReflectionTestUtils.setField(order, "id", (long) orderRows.size() + 1L);
            orderRows.add(order);
            return order;
        });
        when(orders.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(eq(BOT_ID), eq(PLAYER_ID), anyList()))
                .thenAnswer(call -> orderRows.stream().filter(order -> order.getMember().getId() == BOT_ID)
                        .filter(this::active).toList());
        when(orders.findBestPriceExcludingMember(eq(PLAYER_ID), anyString(), eq(BOT_ID)))
                .thenAnswer(call -> counterOrders(call.getArgument(1), Long.MAX_VALUE).stream()
                        .map(Order::getPrice).findFirst());
        when(orders.findBestOwnOppositePrice(eq(BOT_ID), eq(PLAYER_ID), anyString())).thenReturn(Optional.empty());
        when(orders.findBestCounterOrderForUpdate(eq(PLAYER_ID), anyString(), anyLong()))
                .thenAnswer(call -> counterOrders(call.getArgument(1), call.getArgument(2)).stream().findFirst());
        when(orders.findOppositePriceLevels(eq(PLAYER_ID), eq(BOT_ID), anyString(), anyLong()))
                .thenAnswer(call -> counterOrders(call.getArgument(2), call.getArgument(3)).stream()
                        .map(order -> level(order.getSide(), order.getPrice(), order.getRemainingQuantity())).toList());
        when(trades.save(any(Trade.class))).thenAnswer(call -> {
            Trade trade = call.getArgument(0);
            ReflectionTestUtils.setField(trade, "id", (long) tradeRows.size() + 1L);
            tradeRows.add(trade);
            return trade;
        });
        when(trades.findTopByPlayerIdOrderByIdDesc(PLAYER_ID)).thenAnswer(call -> tradeRows.isEmpty()
                ? Optional.empty() : Optional.of(tradeRows.getLast()));
        when(trades.findAllByBuyOrderId(anyLong())).thenAnswer(call -> tradeRows.stream()
                .filter(trade -> trade.getBuyOrderId().equals(call.getArgument(0))).toList());
        TradeSettler settler = new TradeSettler(wallets, holdings, mock(AccountTransactionService.class),
                mock(MarketMakerStateRepository.class), cycles, links);
        OrderExecutor executor = new OrderExecutor(orders, trades, members, wallets, holdings, config,
                new MatchingEngine(orders, trades, settler, clock), new OrderValidator(), clock);
        OrderService orderService = new OrderService(players, orders, wallets, holdings, executor, clock,
                mock(ApplicationEventPublisher.class));
        service = new ValueTradingCycleService(states, cycles, links, mock(PlayerMatchStatRepository.class),
                players, orders, wallets, holdings, mock(BotConfigRepository.class), executor, orderService,
                mock(MarketMakerStrategy.class), new ValueForecastCalculator(),
                new ValueInvestorStrategy(new FairValueCalculator()), new StatScoreCalculator(), new ObjectMapper(), clock);
    }

    @Test
    void sufficientBuyDepthSelectsLastRequiredPriceWithoutGrowingFeeBudgetQuantity() {
        maker(OrderSide.SELL, 4000L, 4L);
        maker(OrderSide.SELL, 4020L, 3L);
        maker(OrderSide.SELL, 4040L, 10L);
        service.evaluate(bot, forecast, 100L);
        Order buy = botOrder();
        assertEquals(4040L, buy.getPrice());
        assertEquals(10L, buy.getQuantity());
        assertEquals(List.of(4L, 3L, 3L), tradeRows.stream().map(Trade::getQuantity).toList());
        assertEquals(List.of(4000L, 4020L, 4040L), tradeRows.stream().map(Trade::getPrice).toList());
        assertEquals(10L, botHolding.getQuantity());
        assertEquals(0L, botWallet.getLockedBalance());
        assertEquals(40_280_450L, cycleRows.getFirst().getSpentUnit());
        assertTrue(cycleRows.getFirst().getSpentUnit() <= cycleRows.getFirst().getBudgetUnit());
    }

    @Test
    void insufficientDepthKeepsSameOrderPriceReservationAndTimeAcrossTicks() {
        maker(OrderSide.SELL, 4000L, 4L);
        maker(OrderSide.SELL, 4020L, 3L);
        maker(OrderSide.SELL, 4100L, 10L);
        service.evaluate(bot, forecast, 100L);
        Order buy = botOrder();
        assertEquals(4050L, buy.getPrice());
        assertEquals(3L, buy.getRemainingQuantity());
        assertEquals(12_180_375L, botWallet.getLockedBalance());
        assertEquals(OrderStatus.PARTIALLY_FILLED, buy.getStatus());
        assertTrue(cycleRows.getFirst().getSpentUnit() + botWallet.getLockedBalance()
                <= cycleRows.getFirst().getBudgetUnit());
        maker(OrderSide.SELL, 4040L, 20L);
        for (long seconds : List.of(60L, 300L, 7200L)) {
            when(clock.instant()).thenReturn(START.plusSeconds(seconds));
            service.evaluate(bot, forecast, 100L);
            assertSame(buy, botOrder());
            assertEquals(START, buy.getCreatedAt());
            assertEquals(4050L, buy.getPrice());
            assertEquals(3L, buy.getRemainingQuantity());
            assertEquals(12_180_375L, botWallet.getLockedBalance());
        }
        verify(orders, times(1)).findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 4050L);
    }

    @Test
    void partialSellDepthSelectsLastRequiredBidAndKeepsOriginalTarget() {
        botHolding.addBought(40L, Money.ptToUnit(40L * 4500L));
        maker(OrderSide.BUY, 5800L, 4L);
        maker(OrderSide.BUY, 5700L, 3L);
        maker(OrderSide.BUY, 5650L, 10L);
        service.evaluate(bot, forecast, 100L);
        Order sell = botOrder();
        assertEquals(5650L, sell.getPrice());
        assertEquals(10L, sell.getQuantity());
        assertEquals(ValueCycleType.PARTIAL_SELL, cycleRows.getFirst().getCycleType());
        assertEquals(10L, cycleRows.getFirst().getFilledQuantity());
        assertEquals(30L, botHolding.getQuantity());
        assertEquals(0L, botHolding.getLockedQuantity());
    }

    @Test
    void fullSellKeepsAllSharesAndClampsOldBidsToCurrentAdmissionUpperBound() {
        botHolding.addBought(10L, Money.ptToUnit(10L * 4000L));
        maker(OrderSide.BUY, 7000L, 4L);
        maker(OrderSide.BUY, 6800L, 3L);
        maker(OrderSide.BUY, 6600L, 10L);
        Forecast lowerForecast = new Forecast(true, 1_000_000L, 1L, 1L, 4000L, 0, null);
        service.evaluate(bot, lowerForecast, 100L);
        Order sell = botOrder();
        assertEquals(6500L, sell.getPrice());
        assertEquals(10L, sell.getQuantity());
        assertEquals(ValueCycleType.FULL_SELL, cycleRows.getFirst().getCycleType());
        assertEquals(List.of(7000L, 6800L, 6600L), tradeRows.stream().map(Trade::getPrice).toList());
        assertEquals(0L, botHolding.getQuantity());
    }

    @Test
    void admittedBuyWithDisappearedDepthWaitsAtLimitWithoutInventingMoreQuantity() {
        maker(OrderSide.SELL, 4000L, 10L);
        when(orders.findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 4050L)).thenReturn(List.of());
        when(orders.findBestCounterOrderForUpdate(eq(PLAYER_ID), eq("SELL"), anyLong()))
                .thenReturn(Optional.empty());
        service.evaluate(bot, forecast, 100L);
        Order buy = botOrder();
        assertEquals(4050L, buy.getPrice());
        assertEquals(10L, buy.getRemainingQuantity());
        assertEquals(40_601_250L, botWallet.getLockedBalance());
        assertEquals(0L, cycleRows.getFirst().getSpentUnit());
    }

    @Test
    void missingAdmissionCannotCreateCycleFromPriceSelection() {
        maker(OrderSide.SELL, 4100L, 10L);
        service.evaluate(bot, forecast, 100L);
        assertTrue(cycleRows.isEmpty());
        assertTrue(orderRows.stream().noneMatch(order -> order.getMember().getId() == BOT_ID));
        verify(orders, never()).findOppositePriceLevels(anyLong(), anyLong(), anyString(), anyLong());
    }

    @Test
    void depthLookupFailureDoesNotBecomeEmptyBookOrSubmissionRejection() {
        maker(OrderSide.SELL, 4000L, 10L);
        BusinessException failure = new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
        when(orders.findOppositePriceLevels(PLAYER_ID, BOT_ID, "SELL", 4050L)).thenThrow(failure);
        assertSame(failure, assertThrows(BusinessException.class, () -> service.evaluate(bot, forecast, 100L)));
        assertTrue(orderRows.stream().noneMatch(order -> order.getMember().getId() == BOT_ID));
        assertEquals(0L, botWallet.getLockedBalance());
    }

    private boolean active(Order order) {
        return order.getStatus() == OrderStatus.NEW || order.getStatus() == OrderStatus.PARTIALLY_FILLED;
    }

    private List<Order> counterOrders(String side, long limit) {
        OrderSide counterSide = OrderSide.valueOf(side);
        Comparator<Order> priceOrder = Comparator.comparingLong(Order::getPrice);
        if (counterSide == OrderSide.BUY) priceOrder = priceOrder.reversed();
        return orderRows.stream().filter(this::active)
                .filter(order -> order.getMember().getId() == OTHER_ID && order.getSide() == counterSide)
                .filter(order -> limit == Long.MAX_VALUE || (counterSide == OrderSide.SELL
                        ? order.getPrice() <= limit : order.getPrice() >= limit))
                .sorted(priceOrder.thenComparing(Order::getId)).toList();
    }

    private void maker(OrderSide side, long price, long quantity) {
        if (side == OrderSide.SELL) {
            otherHolding.addBought(quantity, Money.ptToUnit(price * quantity));
            otherHolding.reserve(quantity);
        } else {
            long amount = Money.ptToUnit(price * quantity);
            otherWallet.reserve(amount + Money.feeCeilUnit(amount, 25));
        }
        Order order = Order.builder().member(otherMember).player(player).orderSide(side).price(price)
                .quantity(quantity).remainingQuantity(quantity).status(OrderStatus.NEW).feeRateSnapshotBp(25)
                .createdAt(START).updatedAt(START).build();
        ReflectionTestUtils.setField(order, "id", (long) orderRows.size() + 1L);
        orderRows.add(order);
    }

    private Order botOrder() {
        List<Order> botOrders = orderRows.stream().filter(order -> order.getMember().getId() == BOT_ID).toList();
        assertEquals(1, botOrders.size());
        return botOrders.getFirst();
    }

    private OrderRepository.OrderBookLevel level(OrderSide side, long price, long quantity) {
        OrderRepository.OrderBookLevel level = mock(OrderRepository.OrderBookLevel.class);
        when(level.getSide()).thenReturn(side.name());
        when(level.getPrice()).thenReturn(price);
        when(level.getQuantity()).thenReturn(quantity);
        return level;
    }
}
