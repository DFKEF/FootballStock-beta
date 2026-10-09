package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.event.TradeExecutedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 성공적으로 커밋된 체결만 실시간 메모리 봉에 반영한다.
 *
 * <p>{@link MatchingEngine}은 주문 트랜잭션 안에서 이벤트를 발행한다. 이 리스너는
 * 같은 트랜잭션이 커밋된 뒤에만 호출되므로, 롤백된 체결이 화면용 봉에 남지 않는다.</p>
 *
 * <p><b>흐름</b> — {@code MatchingEngine}이 {@code TradeExecutedEvent} 발행 → 주문 트랜잭션 커밋 → {@link #handle}
 * → {@code LiveCandleAggregator.aggregate} → 1초마다 {@code LiveCandlePublisher}가 바뀐 봉을 전송.</p>
 */
@Component
@Slf4j
public class AfterCommitTradeEventListener {

    private final LiveCandleAggregator liveCandleAggregator;

    /**
     * 커밋된 체결을 반영할 메모리 봉 집계기를 연결한다.
     *
     * @param liveCandleAggregator 실시간 메모리 봉 집계기
     */
    public AfterCommitTradeEventListener(LiveCandleAggregator liveCandleAggregator) {
        this.liveCandleAggregator = liveCandleAggregator;
    }

    /**
     * 커밋이 끝난 체결을 원래 체결 시각의 1분봉에 누적한다.
     *
     * @param event 커밋된 체결 정보
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handle(TradeExecutedEvent event) {
        liveCandleAggregator.aggregate(event);
        log.debug("Committed trade applied to live candle. playerId={}, price={}, quantity={}, executedAt={}",
                event.playerId(), event.price(), event.quantity(), event.executedAt());
    }
}
