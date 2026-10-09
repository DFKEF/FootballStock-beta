package com.dfkef.footballstock.bot.engine;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.bot.service.BotOrderService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link BotOrderCleanupScheduler} — 봇 주문 TTL 60초 계약을 검증한다 (§7.1b 주문 위생).
 * <p>
 * {@code BotEngine}은 매 틱 cancel-replace로 자기 주문을 갈아치우지만, OFF·RETIRED로
 * 순회에서 빠진 봇의 주문은 아무도 걷지 않는다. 이 청소기가 그 안전망이다.
 */
class BotOrderCleanupSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final BotOrderService botOrderService = mock(BotOrderService.class);
    private final MarketConfigService marketConfigService = mock(MarketConfigService.class);
    private final BotOrderCleanupScheduler sweeper = new BotOrderCleanupScheduler(
            orderRepository,
            botOrderService,
            marketConfigService,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    @DisplayName("TTL이 지난 봇 주문의 회원·종목 조합만 취소한다")
    void cancelsExpiredBotOrderOwners() {
        when(marketConfigService.getLong("bot_order_ttl_seconds")).thenReturn(60L);
        when(orderRepository.findExpiredBotOrderOwners(NOW.minusSeconds(60L)))
                .thenReturn(List.of(
                        new OrderRepository.BotOrderOwner(41L, 7L),
                        new OrderRepository.BotOrderOwner(42L, 8L)
                ));

        sweeper.tick();

        verify(botOrderService).cancelExpiredBotOrders(41L, 7L, NOW.minusSeconds(60L));
        verify(botOrderService).cancelExpiredBotOrders(42L, 8L, NOW.minusSeconds(60L));
    }

    @Test
    @DisplayName("TTL이 지난 주문이 없으면 아무것도 취소하지 않는다")
    void doesNothingWithoutExpiredOrders() {
        when(marketConfigService.getLong("bot_order_ttl_seconds")).thenReturn(60L);
        when(orderRepository.findExpiredBotOrderOwners(NOW.minusSeconds(60L)))
                .thenReturn(List.of());

        sweeper.tick();

        verify(botOrderService, never()).cancelExpiredBotOrders(anyLong(), anyLong(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("한 봇의 취소 실패가 다음 봇의 청소를 막지 않는다")
    void isolatesCancelFailureBetweenBots() {
        when(marketConfigService.getLong("bot_order_ttl_seconds")).thenReturn(60L);
        when(orderRepository.findExpiredBotOrderOwners(NOW.minusSeconds(60L)))
                .thenReturn(List.of(
                        new OrderRepository.BotOrderOwner(41L, 7L),
                        new OrderRepository.BotOrderOwner(42L, 8L)
                ));
        doThrow(new BusinessException(ErrorCode.PLAYER_NOT_FOUND))
                .when(botOrderService).cancelExpiredBotOrders(41L, 7L, NOW.minusSeconds(60L));

        sweeper.tick();

        verify(botOrderService).cancelExpiredBotOrders(42L, 8L, NOW.minusSeconds(60L));
    }
}
