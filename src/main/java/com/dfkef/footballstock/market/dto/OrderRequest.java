package com.dfkef.footballstock.market.dto;

import com.dfkef.footballstock.market.domain.OrderSide;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 신규 지정가 주문 요청.
 * <p>
 * <b>만드는 곳</b> — 사용자 요청 본문({@code POST /api/orders/post}), {@code BotEngine}(전략의 {@code OrderIntent}에 LOW 수량 배율을 적용해 변환),
 * {@code OrderService.modifyOrder}(기존 주문의 종목·방향 + 새 가격·수량).
 * <b>쓰는 곳</b> — {@code OrderService.placeOrder}.
 *
 * @param playerId 주문할 선수 ID
 * @param side 매수·매도 방향
 * @param price 지정가(pt). 기준가 ±30% 밴드는 서비스에서 검사한다
 * @param quantity 주문 수량(주)
 */
public record OrderRequest(
        @NotNull Long playerId,
        @NotNull OrderSide side,
        @Positive long price,
        @Min(1) long quantity
) {
}
