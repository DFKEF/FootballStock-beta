package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.BotOrderSignal;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * 주문 근거 저장소. 접수·종료는 선수 락을 먼저 잡고 같은 의도 행을 잠근다.
 * <p>
 * <b>호출하는 곳</b> — {@code BotDecisionService}(판단 결과 저장), {@code BotOrderService}(접수·무효화·TTL 제외 판단), {@code BotContextFactory.loadSignals}(전략 입력 복구).
 */
public interface BotOrderSignalRepository extends JpaRepository<BotOrderSignal, Long> {
    /** 봇·종목의 모든 근거를 만든 순서대로. 전략 입력 복구, PENDING 목록, 방향별 활성 수 세기에 쓴다. */
    List<BotOrderSignal> findByBotIdAndPlayerIdOrderByIdAsc(long botId, long playerId);
    /** 종목의 모든 봇 근거. 호출: {@code BotOrderService.cancelActiveBotOrders}(강도 전환 때 무효화·LOW 유지 대상 고르기). */
    List<BotOrderSignal> findByPlayerIdOrderByIdAsc(long playerId);
    /** 같은 근거 키가 이미 있는지. 호출: {@code BotDecisionService.saveDecision}(같은 근거에 예산을 다시 배정하지 않는다). */
    Optional<BotOrderSignal> findByBotIdAndSignalKey(long botId, String signalKey);

    /**
     * 근거 행 하나를 쓰기 락과 함께 읽는다. 같은 PENDING을 두 경로가 동시에 접수하지 못하게 한다.
     * 호출: {@code BotOrderService.submitBotSignal}(선수 락 다음 순서).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select signal from BotOrderSignal signal where signal.id = :id")
    Optional<BotOrderSignal> findWithLockById(long id);
}
