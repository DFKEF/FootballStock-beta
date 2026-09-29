package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.ValueBotState;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Value 봇별 전망 추적 상태 저장소. 키는 봇 회원 ID다.
 * <p>
 * <b>호출하는 곳</b> — {@code ValueTradingCycleService}(선수 락 아래 조회·저장).
 */
public interface ValueBotStateRepository extends JpaRepository<ValueBotState, Long> {
}
