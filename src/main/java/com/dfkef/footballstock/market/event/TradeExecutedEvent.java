package com.dfkef.footballstock.market.event;

import java.time.Instant;

/**
 * 커밋된 체결을 실시간 봉 집계에 전달하는 입력값.
 * <p>
 * <b>발행하는 곳</b> — {@code MatchingEngine.match}(체결 한 건마다, 주문 트랜잭션 안).
 * <b>받는 곳</b> — {@code AfterCommitTradeEventListener.handle}(커밋 뒤 {@code LiveCandleAggregator}에 반영). 롤백되면 전달되지 않는다.
 *
 * @param playerId 체결된 선수 종목 ID
 * @param price 체결가(pt)
 * @param quantity 체결 수량
 * @param executedAt 체결이 발생한 시각. 이 시각으로 반영할 1분 구간을 정한다
 */
public record TradeExecutedEvent(
        long playerId,
        long price,
        long quantity,
        Instant executedAt
) {
}
