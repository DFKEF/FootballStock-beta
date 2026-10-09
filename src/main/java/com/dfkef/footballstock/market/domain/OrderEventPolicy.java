package com.dfkef.footballstock.market.domain;

/**
 * 주문 명령의 동기 이벤트 발행 여부.
 * <p>
 * 일반 명령은 PUBLISH를 사용한다. 명령 내부에서 이미 호가 갱신을 관리하는 호출은
 * SUPPRESS로 중복 호출을 막는다. 검증·예약·매칭·예약 해제 동작에는 영향을 주지 않는다.
 * <p><b>PUBLISH면 일어나는 일</b>
 * <ul>
 *   <li>{@code OrderService}가 주문 전에 {@code OrderSubmissionStarted}, 주문·취소 뒤에 {@code OrderBookChanged}를 보낸다.</li>
 *   <li>{@code BotOrderService}가 받아 MM 호가를 갱신한다.</li>
 * </ul>
 * <p><b>PUBLISH를 쓰는 곳</b>
 * <ul>
 *   <li>{@code OrderController}: 사용자 주문·취소</li>
 *   <li>{@code BotEngine}: 기존 일반 봇 주문</li>
 * </ul>
 * <p><b>SUPPRESS를 쓰는 곳</b>
 * <ul>
 *   <li>{@code BotOrderService}·{@code MarketMakerOrderManager}·{@code ValueTradingCycleService}</li>
 *   <li>이들은 MM 갱신을 앞뒤로 직접 부른다. 알림까지 켜면 같은 갱신이 두 번 돌거나, MM 갱신이 자기 자신을 다시 부른다.</li>
 * </ul>
 */
public enum OrderEventPolicy {
    PUBLISH,
    SUPPRESS
}
