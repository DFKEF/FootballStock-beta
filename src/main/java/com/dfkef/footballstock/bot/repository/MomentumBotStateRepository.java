package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.MomentumBotState;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 모멘텀 봇·종목 판단 상태의 저장·복구. 키는 봇 회원 ID다.
 * <b>호출하는 곳</b> — {@code BotDecisionService.saveDecision}(저장), {@code BotContextFactory.momentumInput}(복구).
 */
public interface MomentumBotStateRepository extends JpaRepository<MomentumBotState, Long> {
}
