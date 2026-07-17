package com.dfkef.footballstock.market.dto;

public record OrderResponse(
        long orderId,
        String status,
        long filledQuantity,
        long remainingQuantity
) {
}
