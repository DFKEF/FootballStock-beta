package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.MarketMakerState;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 수량 기반 MM 종목 상태 저장소. 키는 선수 ID다.
 * <p>
 * <b>호출하는 곳</b> — {@code MarketMakerReconciler}(정합화), {@code TradeSettler}(N 갱신),
 * {@code BotEngine}(새 MM 종목 판정), {@code BotProvisioningService}(상장 때 생성).
 * 값을 바꾸는 호출부는 선수 행 락을 먼저 잡는다.
 */
public interface MarketMakerStateRepository extends JpaRepository<MarketMakerState, Long> {
}
