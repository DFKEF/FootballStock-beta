package com.dfkef.footballstock.market.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Wallet;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DomainMutationInvariantTest {

    private static final Instant NOW = Instant.parse("2026-07-29T00:00:00Z");

    @Test
    void walletMovesOnlyTheRequestedAmountAcrossAvailableAndReservedBalances() {
        Wallet wallet = wallet(1_000L, 0L);

        wallet.reserve(400L);
        assertEquals(600L, wallet.getBalance());
        assertEquals(400L, wallet.getLockedBalance());

        wallet.settleReserved(250L);
        assertEquals(600L, wallet.getBalance());
        assertEquals(150L, wallet.getLockedBalance());

        wallet.releaseReserved(150L);
        wallet.deposit(100L);
        wallet.withdraw(50L);

        assertEquals(800L, wallet.getBalance());
        assertEquals(0L, wallet.getLockedBalance());
    }

    @Test
    void walletUsesInsufficientBalanceErrorForReservationAndDirectWithdrawal() {
        Wallet wallet = wallet(100L, 0L);

        BusinessException reserveError = assertThrows(
                BusinessException.class,
                () -> wallet.reserve(101L)
        );
        BusinessException withdrawError = assertThrows(
                BusinessException.class,
                () -> wallet.withdraw(101L)
        );

        assertEquals(ErrorCode.INSUFFICIENT_BALANCE, reserveError.getErrorCode());
        assertEquals(ErrorCode.INSUFFICIENT_BALANCE, withdrawError.getErrorCode());
        assertEquals(100L, wallet.getBalance());
        assertEquals(0L, wallet.getLockedBalance());
    }

    @Test
    void holdingMovesReservedSharesAndRemovesAverageCostProportionally() {
        Holding holding = holding(10L, 0L, 1_000L);

        holding.reserve(4L);
        assertEquals(6L, holding.getQuantity());
        assertEquals(4L, holding.getLockedQuantity());

        long removedCost = holding.removeSold(2L);
        assertEquals(6L, holding.getQuantity());
        assertEquals(2L, holding.getLockedQuantity());
        assertEquals(800L, holding.getTotalCost());
        assertEquals(200L, removedCost);

        holding.releaseReserved(2L);
        holding.addBought(2L, 300L);

        assertEquals(10L, holding.getQuantity());
        assertEquals(0L, holding.getLockedQuantity());
        assertEquals(1_100L, holding.getTotalCost());
    }

    @Test
    void sellingTheEntireReservedHoldingRemovesAllCost() {
        Holding holding = holding(0L, 10L, 1_001L);

        long removedCost = holding.removeSold(10L);

        assertEquals(0L, holding.getQuantity());
        assertEquals(0L, holding.getLockedQuantity());
        assertEquals(0L, holding.getTotalCost());
        assertEquals(1_001L, removedCost);
    }

    @Test
    void orderMovesFromNewThroughPartialFillToFilled() {
        Order order = order(OrderStatus.NEW, 10L);
        Instant firstFillAt = NOW;
        Instant finalFillAt = NOW.plusSeconds(1L);

        order.fill(4L, firstFillAt);
        assertEquals(OrderStatus.PARTIALLY_FILLED, order.getStatus());
        assertEquals(6L, order.getRemainingQuantity());
        assertEquals(firstFillAt, order.getUpdatedAt());

        order.fill(6L, finalFillAt);
        assertEquals(OrderStatus.FILLED, order.getStatus());
        assertEquals(0L, order.getRemainingQuantity());
        assertEquals(finalFillAt, order.getUpdatedAt());
    }

    @Test
    void walletRejectsInvalidAmountsWithoutChangingState() {
        Wallet wallet = wallet(100L, 10L);

        assertThrows(IllegalArgumentException.class, () -> wallet.reserve(0L));
        assertThrows(IllegalArgumentException.class, () -> wallet.withdraw(-1L));
        assertThrows(IllegalArgumentException.class, () -> wallet.deposit(-1L));
        assertThrows(IllegalStateException.class, () -> wallet.releaseReserved(11L));
        assertThrows(IllegalStateException.class, () -> wallet.settleReserved(11L));

        assertEquals(100L, wallet.getBalance());
        assertEquals(10L, wallet.getLockedBalance());
    }

    @Test
    void holdingRejectsInvalidAmountsWithoutChangingState() {
        Holding holding = holding(10L, 5L, 1_000L);

        assertThrows(IllegalArgumentException.class, () -> holding.reserve(0L));
        assertThrows(IllegalArgumentException.class, () -> holding.releaseReserved(-1L));
        assertThrows(IllegalArgumentException.class, () -> holding.addBought(-1L, 100L));
        assertThrows(IllegalArgumentException.class, () -> holding.addBought(1L, -1L));
        assertThrows(IllegalStateException.class, () -> holding.removeSold(6L));

        assertEquals(10L, holding.getQuantity());
        assertEquals(5L, holding.getLockedQuantity());
        assertEquals(1_000L, holding.getTotalCost());
    }

    @Test
    void holdingUsesInsufficientHoldingErrorWhenReservationExceedsAvailableShares() {
        Holding holding = holding(10L, 0L, 1_000L);

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> holding.reserve(11L)
        );

        assertEquals(ErrorCode.INSUFFICIENT_HOLDING, exception.getErrorCode());
        assertEquals(10L, holding.getQuantity());
        assertEquals(0L, holding.getLockedQuantity());
    }

    @Test
    void orderRejectsInvalidFillWithoutChangingState() {
        Order order = order(OrderStatus.NEW, 10L);

        assertThrows(IllegalArgumentException.class, () -> order.fill(0L, NOW));
        assertThrows(IllegalArgumentException.class, () -> order.fill(-1L, NOW));
        assertThrows(IllegalArgumentException.class, () -> order.fill(11L, NOW));
        order.cancel(NOW);
        assertThrows(IllegalStateException.class, () -> order.fill(1L, NOW.plusSeconds(1L)));

        assertEquals(OrderStatus.CANCELLED, order.getStatus());
        assertEquals(10L, order.getRemainingQuantity());
    }

    @Test
    void orderRejectsRepeatedCancellationAndCancellationAfterFill() {
        Order cancelled = order(OrderStatus.NEW, 10L);
        cancelled.cancel(NOW);

        BusinessException repeatedCancellation = assertThrows(
                BusinessException.class,
                () -> cancelled.cancel(NOW.plusSeconds(1L))
        );
        BusinessException filledCancellation = assertThrows(
                BusinessException.class,
                () -> order(OrderStatus.FILLED, 0L).cancel(NOW)
        );

        assertEquals(ErrorCode.ORDER_NOT_CANCELABLE, repeatedCancellation.getErrorCode());
        assertEquals(ErrorCode.ORDER_NOT_CANCELABLE, filledCancellation.getErrorCode());
    }

    private static Wallet wallet(long balance, long lockedBalance) {
        Wallet wallet = newInstance(Wallet.class);
        setField(wallet, "balance", balance);
        setField(wallet, "lockedBalance", lockedBalance);
        return wallet;
    }

    private static Holding holding(long quantity, long lockedQuantity, long totalCost) {
        Holding holding = newInstance(Holding.class);
        setField(holding, "quantity", quantity);
        setField(holding, "lockedQuantity", lockedQuantity);
        setField(holding, "totalCost", totalCost);
        return holding;
    }

    private static Order order(OrderStatus status, long remainingQuantity) {
        Order order = newInstance(Order.class);
        setField(order, "status", status);
        setField(order, "remainingQuantity", remainingQuantity);
        setField(order, "updatedAt", NOW.minusSeconds(1L));
        return order;
    }

    private static <T> T newInstance(Class<T> type) {
        try {
            Constructor<T> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot instantiate fixture: " + type.getSimpleName(), e);
        }
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot set fixture field: " + name, e);
        }
    }
}
