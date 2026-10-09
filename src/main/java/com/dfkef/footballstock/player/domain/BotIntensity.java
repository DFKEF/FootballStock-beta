package com.dfkef.footballstock.player.domain;

/**
 * 종목(선수) 하나에 붙은 봇 41마리 전원의 활동 강도(D10). 봇 한 마리 단위가 아니라 종목 단위 설정이다.
 * <p>
 * 관리자가 수동으로 바꾼다({@code PATCH /api/admin/players/{id}/bot-intensity} → {@code ListingService.changeBotIntensity}).
 * 실유저 호가가 두터워진 종목만 {@code HIGH → LOW}로 낮춰 유동성 공급자를 봇에서 유저로 옮기는 것이 목적이다(S11).
 * 봇 한 마리의 은퇴 여부는 이것이 아니라 {@code BotConfig.status}다.
 * <p>
 * <b>읽는 곳</b> — {@code BotEngine}(틱마다 평가 여부·수량 결정), {@code OrderService}(OFF 종목의 봇 주문 접수 거절).
 */
public enum BotIntensity {
    /** 모든 틱에서 평가하고 기본 수량으로 주문한다. 상장 때 기본값. */
    HIGH,
    /** 일부 틱만 평가하고 주문 수량을 줄인다(참여율·수량 배율은 {@code market_config}). HIGH에서 내릴 때 기존 봇 주문을 한 번 일괄 취소한다. */
    LOW,
    /** 봇 평가를 멈추고 이 종목의 봇 미체결 주문을 일괄 취소한다. 봇 버그 격리용 비상 스위치다(S14). */
    OFF
}
