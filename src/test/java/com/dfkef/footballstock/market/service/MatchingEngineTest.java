package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.service.NotificationService;
import com.dfkef.footballstock.user.dto.NotificationCreateData;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** {@link MatchingEngine}의 최우선 호가 반복 체결과 주문 방향 매핑을 검증한다. */
class MatchingEngineTest {

    private static final long PLAYER_ID = 1L;
    private static final Instant NOW = Instant.parse("2026-07-30T00:00:00Z");

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final TradeSettler tradeSettler = mock(TradeSettler.class);
    private final NotificationService notificationService = mock(NotificationService.class);
    private final MatchingEngine engine = new MatchingEngine(
            orderRepository,
            tradeRepository,
            tradeSettler,
            Clock.fixed(NOW, ZoneOffset.UTC), event -> { }, notificationService
    );

    @Test
    @DisplayName("반대편 주문이 없으면 체결 없이 빈 목록을 반환한다")
    void emptyBookProducesNoTrades() {
        Order incoming = order(10L, 100L, OrderSide.BUY, 5_030L, 10L);
        when(orderRepository.findBestCounterOrderForUpdate(PLAYER_ID, OrderSide.SELL.name(), 5_030L))
                .thenReturn(Optional.empty());

        List<Trade> result = engine.match(incoming);

        assertTrue(result.isEmpty());
        verify(orderRepository).findBestCounterOrderForUpdate(
                PLAYER_ID, OrderSide.SELL.name(), 5_030L);
        verify(tradeRepository, never()).save(any());
        verify(tradeSettler, never()).settle(any(Trade.class), any(), any(), anyLong(), anyLong());
    }

    @Test
    @DisplayName("BUY 주문은 maker인 SELL 가격으로 부분 체결하고 정확한 Trade를 저장한다")
    void buyIncomingUsesSellMakerPrice() {
        Order incoming = order(10L, 100L, OrderSide.BUY, 5_030L, 10L);
        Order bestSell = order(20L, 200L, OrderSide.SELL, 5_000L, 4L);
        when(orderRepository.findBestCounterOrderForUpdate(PLAYER_ID, OrderSide.SELL.name(), 5_030L))
                .thenReturn(Optional.of(bestSell))
                .thenReturn(Optional.empty());

        Trade savedTrade = mock(Trade.class);
        when(savedTrade.getId()).thenReturn(101L);
        when(tradeRepository.save(any(Trade.class))).thenReturn(savedTrade);

        List<Trade> result = engine.match(incoming);

        assertEquals(List.of(savedTrade), result);
        ArgumentCaptor<Trade> captor = ArgumentCaptor.forClass(Trade.class);
        verify(tradeRepository).save(captor.capture());
        Trade trade = captor.getValue();
        assertEquals(PLAYER_ID, trade.getPlayerId());
        assertEquals(10L, trade.getBuyOrderId());
        assertEquals(20L, trade.getSellOrderId());
        assertEquals(100L, trade.getBuyerId());
        assertEquals(200L, trade.getSellerId());
        assertEquals(5_000L, trade.getPrice());
        assertEquals(4L, trade.getQuantity());
        assertEquals(NOW, trade.getExecutedAt());
        verify(tradeSettler).settle(savedTrade, incoming, bestSell, 5_000L, 4L);
        assertEquals(6L, incoming.getRemainingQuantity());
        assertEquals(OrderStatus.PARTIALLY_FILLED, incoming.getStatus());
        assertEquals(0L, bestSell.getRemainingQuantity());
        assertEquals(OrderStatus.FILLED, bestSell.getStatus());
        ArgumentCaptor<NotificationCreateData> notices = ArgumentCaptor.forClass(NotificationCreateData.class);
        verify(notificationService, times(2)).createNotification(notices.capture());
        assertEquals("101", notices.getAllValues().getFirst().sourceKey());
        assertEquals(20_000_000L, notices.getAllValues().getFirst().amountUnit());
    }

    @Test
    @DisplayName("incoming 잔량이 maker보다 작으면 incoming 잔량만 체결하고 반복을 끝낸다")
    void incomingQuantityCanBeSmallerThanMakerQuantity() {
        Order incoming = order(10L, 100L, OrderSide.BUY, 5_030L, 4L);
        Order bestSell = order(20L, 200L, OrderSide.SELL, 5_000L, 10L);
        when(orderRepository.findBestCounterOrderForUpdate(PLAYER_ID, OrderSide.SELL.name(), 5_030L))
                .thenReturn(Optional.of(bestSell));

        Trade savedTrade = mock(Trade.class);
        when(savedTrade.getId()).thenReturn(103L);
        when(tradeRepository.save(any(Trade.class))).thenReturn(savedTrade);

        List<Trade> result = engine.match(incoming);

        assertEquals(List.of(savedTrade), result);
        ArgumentCaptor<Trade> captor = ArgumentCaptor.forClass(Trade.class);
        verify(tradeRepository).save(captor.capture());
        assertEquals(4L, captor.getValue().getQuantity());
        verify(tradeSettler).settle(savedTrade, incoming, bestSell, 5_000L, 4L);
        assertEquals(0L, incoming.getRemainingQuantity());
        assertEquals(OrderStatus.FILLED, incoming.getStatus());
        assertEquals(6L, bestSell.getRemainingQuantity());
        assertEquals(OrderStatus.PARTIALLY_FILLED, bestSell.getStatus());
        verify(orderRepository).findBestCounterOrderForUpdate(
                PLAYER_ID, OrderSide.SELL.name(), 5_030L);
    }

    @Test
    @DisplayName("SELL 주문이 들어오면 대기 중인 BUY를 매수 주문으로 기록한다")
    void sellIncomingMapsBuyAndSellCorrectly() {
        Order incoming = order(30L, 300L, OrderSide.SELL, 4_900L, 10L);
        Order bestBuy = order(40L, 400L, OrderSide.BUY, 5_000L, 10L);
        when(orderRepository.findBestCounterOrderForUpdate(PLAYER_ID, OrderSide.BUY.name(), 4_900L))
                .thenReturn(Optional.of(bestBuy));

        Trade savedTrade = mock(Trade.class);
        when(savedTrade.getId()).thenReturn(102L);
        when(tradeRepository.save(any(Trade.class))).thenReturn(savedTrade);

        engine.match(incoming);

        ArgumentCaptor<Trade> captor = ArgumentCaptor.forClass(Trade.class);
        verify(tradeRepository).save(captor.capture());
        Trade trade = captor.getValue();
        assertEquals(40L, trade.getBuyOrderId());
        assertEquals(30L, trade.getSellOrderId());
        assertEquals(400L, trade.getBuyerId());
        assertEquals(300L, trade.getSellerId());
        assertEquals(5_000L, trade.getPrice());
        verify(tradeSettler).settle(savedTrade, bestBuy, incoming, 5_000L, 10L);
        assertEquals(OrderStatus.FILLED, incoming.getStatus());
        assertEquals(OrderStatus.FILLED, bestBuy.getStatus());
        assertEquals(0L, incoming.getRemainingQuantity());
        assertEquals(0L, bestBuy.getRemainingQuantity());
    }

    @Test
    @DisplayName("한 incoming 주문이 여러 maker 주문과 체결되면 Trade를 각각 저장한다")
    void incomingCanMatchMultipleOrders() {
        Order incoming = order(10L, 100L, OrderSide.BUY, 5_030L, 10L);
        Order firstSell = order(20L, 200L, OrderSide.SELL, 5_000L, 4L);
        Order secondSell = order(21L, 201L, OrderSide.SELL, 5_010L, 6L);
        when(orderRepository.findBestCounterOrderForUpdate(PLAYER_ID, OrderSide.SELL.name(), 5_030L))
                .thenReturn(Optional.of(firstSell))
                .thenReturn(Optional.of(secondSell));

        Trade firstTrade = mock(Trade.class);
        Trade secondTrade = mock(Trade.class);
        when(firstTrade.getId()).thenReturn(101L);
        when(secondTrade.getId()).thenReturn(102L);
        when(tradeRepository.save(any(Trade.class))).thenReturn(firstTrade, secondTrade);

        List<Trade> result = engine.match(incoming);

        assertEquals(List.of(firstTrade, secondTrade), result);
        verify(tradeRepository, times(2)).save(any(Trade.class));
        verify(tradeSettler).settle(firstTrade, incoming, firstSell, 5_000L, 4L);
        verify(tradeSettler).settle(secondTrade, incoming, secondSell, 5_010L, 6L);
        assertEquals(0L, incoming.getRemainingQuantity());
        assertEquals(OrderStatus.FILLED, incoming.getStatus());
        assertEquals(0L, firstSell.getRemainingQuantity());
        assertEquals(0L, secondSell.getRemainingQuantity());
        assertEquals(OrderStatus.FILLED, firstSell.getStatus());
        assertEquals(OrderStatus.FILLED, secondSell.getStatus());
    }

    private Order order(long orderId, long memberId, OrderSide side, long price, long remainingQuantity) {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(memberId);

        Order order = Order.builder().member(member).player(player).orderSide(side)
                .price(price).quantity(remainingQuantity).remainingQuantity(remainingQuantity)
                .status(OrderStatus.NEW).feeRateSnapshotBp(25).createdAt(NOW).updatedAt(NOW).build();
        org.springframework.test.util.ReflectionTestUtils.setField(order, "id", orderId);
        return order;
    }
}
