package com.dfkef.footballstock.bot.repository;

import com.dfkef.footballstock.bot.domain.ValueCycleStatus;
import com.dfkef.footballstock.bot.domain.ValueTradingCycle;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Value 매매 회차 저장소.
 * <p>
 * <b>호출하는 곳</b> — {@code ValueTradingCycleService}(회차 조회·생성·종료), {@code TradeSettler}(체결 사용량).
 * 호출부는 선수 행 락을 먼저 잡는다.
 */
public interface ValueTradingCycleRepository extends JpaRepository<ValueTradingCycle, Long> {

    /**
     * 봇·종목의 닫히지 않은 회차를 ID 순으로 조회한다.
     *
     * @param botId Value 봇 회원 ID
     * @param playerId 종목 ID
     * @param statusList 조회할 상태 — 보통 {@code OPEN}·{@code SUSPENDED}
     * @return 해당 상태의 회차
     */
    List<ValueTradingCycle> findByBotIdAndPlayerIdAndStatusInOrderByIdAsc(
            long botId, long playerId, List<ValueCycleStatus> statusList);
}
