package com.dfkef.footballstock.bot.dto;

import com.dfkef.footballstock.market.domain.OrderSide;

/**
 * 전략이 계산하고 BotEngine이 일반 주문 접수 경로로 전달하는 주문 의도 (D9).
 *
 * @param playerId 주문할 내부 선수 ID
 * @param side 매수 또는 매도 방향
 * @param price 지정가(pt)
 * @param quantity 주문 수량(주)
 */
public record OrderIntent(long playerId, OrderSide side, long price, long quantity) {
}
