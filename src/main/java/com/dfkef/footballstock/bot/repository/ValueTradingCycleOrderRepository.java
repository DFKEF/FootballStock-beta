package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.ValueTradingCycleOrder;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 주문 ↔ Value 회차 연결 저장소. 키는 주문 ID라 {@code findById(orderId)}가 "이 주문의 회차"를 찾는 조회다.
 * <p>
 * <b>호출하는 곳</b> — {@code ValueTradingCycleService.submit의 beforeMatch}(연결 저장), {@code TradeSettler.settle}(체결 주문의 회차 찾기),
 * {@code ValueTradingCycleService.cycleId}(활성 주문을 회차별로 나누기).
 */
public interface ValueTradingCycleOrderRepository extends JpaRepository<ValueTradingCycleOrder, Long> {
}
