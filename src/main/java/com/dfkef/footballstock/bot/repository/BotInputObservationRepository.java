package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.BotObservationType;

import com.dfkef.footballstock.bot.domain.BotInputObservation;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 봇별 관측 기록은 판단 트랜잭션에서 저장하고 Context 복구 때 읽는다.
 * <p>
 * <b>호출하는 곳</b> — {@code BotDecisionService.saveDecision}(저장), {@code BotContextFactory}(이미 본 입력 거르기·종료 경기 정리 판단).
 */
public interface BotInputObservationRepository extends JpaRepository<BotInputObservation, Long> {
    /** 봇 하나가 지금까지 본 모든 입력. 호출: {@code BotContextFactory.create}(본 평점·사건을 다시 노출하지 않는다). */
    List<BotInputObservation> findByBotId(long botId);
    /** 이 봇이 이 입력을 이미 봤는지. 호출: {@code BotDecisionService.saveDecision}(중복 저장 방지), {@code BotContextFactory.fixtureObserved}. */
    boolean existsByBotIdAndInputKindAndInputKey(long botId, BotObservationType inputKind, String inputKey);
}
