package com.dfkef.footballstock.economy.dto;

import java.time.Instant;

public record AccountTransactionResponse(
        String groupId,
        String reason,
        long cashDeltaPt,
        long shareDelta,
        Long playerId,
        Instant createdAt
) {
}
