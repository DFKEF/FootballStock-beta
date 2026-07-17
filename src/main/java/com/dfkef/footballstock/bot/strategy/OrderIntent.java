package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.market.domain.OrderSide;

/** 전략의 출력 — BotEngine이 이를 유저와 동일한 OrderService 주문으로 변환 (D9). */
public record OrderIntent(long playerId, OrderSide side, long price, long quantity) {
}
