package com.dfkef.footballstock.bot.domain;

/**
 * 봇 설정과 주문 근거에 저장하는 전략 종류.
 * <p>
 * {@code BotSetupService}가 설정을 만들고 {@code BotEngine}이 전략 구현체를 선택한다.
 * {@code BotContextFactory}·{@code BotOrderService}는 입력과 주문 관리 정책을 구분할 때 사용한다.
 * DB에는 열거형 이름을 저장하므로 기존 전략 문자열과 호환된다.
 */
public enum BotStrategyType {
    /** 시장조성 — 양방향 호가로 유동성을 공급한다. */
    MM,
    /** 실적투자 — 기대 배당과 공정가를 기준으로 판단한다. */
    VALUE,
    /** 모멘텀 — 실제 닫힌 봉의 추세 구조로 판단한다. */
    MOMENTUM,
    /** 패닉 — 경기 이벤트와 유효 평점 변화에 반응한다. */
    PANIC
}
