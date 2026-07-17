package com.dfkef.footballstock.market.dto;

import java.time.Instant;

public record TradeResponse(long price, long quantity, Instant executedAt) {
}
