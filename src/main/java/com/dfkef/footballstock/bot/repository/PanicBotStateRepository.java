package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.PanicBotState;
import com.dfkef.footballstock.bot.domain.PanicBotStateId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 패닉의 경기별 워터마크와 팀 문맥을 저장·복구한다.
 * <b>호출하는 곳</b> — {@code BotDecisionService.saveDecision}(저장), {@code BotContextFactory.create}(복구).
 */
public interface PanicBotStateRepository extends JpaRepository<PanicBotState, PanicBotStateId> {
    /**
     * 봇의 경기별 상태를 오래 갱신된 순으로 읽는다. 맨 뒤가 가장 최근 경기다.
     * 호출: {@code BotContextFactory.create}(새 평점·사건이 없을 때 마지막 경기 상태를 이어 쓴다).
     */
    List<PanicBotState> findByBotIdOrderByUpdatedAtAsc(long botId);
}
