package com.dfkef.footballstock.market.dto;

public record HoldingResponse(
        long playerId,
        String playerName,
        long quantity,
        long lockedQuantity,
        long lastPricePt
) {
}
