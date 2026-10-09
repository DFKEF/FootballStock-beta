package com.dfkef.footballstock.market.dto;

import java.time.Instant;

/**
 * 최근 체결 한 건.
 * <p>
 * <b>만드는 곳</b> — {@code MarketQueryService.getRecentTrades}. <b>쓰는 곳</b> — {@code GET /api/players/{id}/trades}.
 *
 * @param price 체결가(pt)
 * @param quantity 체결 수량
 * @param executedAt 체결 시각
 */
public record TradeResponse(long price, long quantity, Instant executedAt) {
}
