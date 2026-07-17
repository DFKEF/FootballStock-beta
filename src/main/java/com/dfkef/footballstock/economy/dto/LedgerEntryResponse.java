package com.dfkef.footballstock.economy.dto;

import java.time.Instant;

public record LedgerEntryResponse(
        String txnGroupId,
        String reason,
        long cashDeltaPt,
        long shareDelta,
        Long playerId,
        Instant createdAt
) {
}
