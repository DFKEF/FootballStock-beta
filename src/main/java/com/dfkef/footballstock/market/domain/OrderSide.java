package com.dfkef.footballstock.market.domain;

/** 주문 방향 — 매수({@code BUY})는 현금을, 매도({@code SELL})는 보유 수량을 접수 때 예약한다({@code OrderService.placeOrder}). */
public enum OrderSide {
    BUY, SELL
}
