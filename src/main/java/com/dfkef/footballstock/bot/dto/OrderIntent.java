package com.dfkef.footballstock.bot.dto;

import com.dfkef.footballstock.market.domain.OrderSide;

/**
 * 전략이 계산하고 BotEngine이 일반 주문 접수 경로로 전달하는 주문 의도 (D9).
 * <p>
 * <b>만드는 곳</b> — 각 {@code BotStrategy.evaluate}.
 * <b>쓰는 곳</b> — {@code BotEngine.tick}이 LOW 수량 배율을 적용해 {@code OrderRequest}로 바꾸고 {@code OrderService.placeOrder}로 제출한다.
 *
 * @param playerId 주문할 내부 선수 ID
 * @param side 매수 또는 매도 방향
 * @param price 지정가(pt)
 * @param quantity 주문 수량(주)
 */
public record OrderIntent(long playerId, OrderSide side, long price, long quantity) {
    /** 선수·방향·지정가를 유지하고 주문 수량(주)만 바꾼다. */
    public OrderIntent withQuantity(long quantity) {
        return new OrderIntent(playerId, side, price, quantity);
    }

    /** 확정한 선수·방향·수량은 유지하고 최초 지정가(pt)를 선택한다. 호출: {@code BotDecisionData.Signal.withPriceSelection}. */
    public OrderIntent withPrice(long price) {
        return new OrderIntent(playerId, side, price, quantity);
    }
}
