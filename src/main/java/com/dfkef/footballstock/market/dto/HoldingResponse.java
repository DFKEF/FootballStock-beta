package com.dfkef.footballstock.market.dto;

/**
 * 보유 종목 조회 응답. 원가·평단·평가금액·평가손익은 모두 내부 최소 단위인 unit이다.
 * 평단과 평가값은 저장하지 않고 {@code Holding.totalCost}와 최근 체결가로 조회 시 계산한다.
 */
public record HoldingResponse(
        long playerId,
        String playerName,
        long quantity,
        long lockedQuantity,
        long lastPricePt,
        long totalCostUnit,
        long averagePriceUnit,
        long marketValueUnit,
        long unrealizedPnlUnit
) {
}
