package com.dfkef.footballstock.market.dto;

import com.dfkef.footballstock.market.domain.OrderSide;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record OrderRequest(
        @NotNull Long playerId,
        @NotNull OrderSide side,
        @Positive long price,
        @Min(1) long quantity
) {
}
