package com.dfkef.footballstock.market.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

/**
 * 기존 주문을 취소하고 다시 접수할 때 바꿀 가격과 수량.
 * <p>
 * 종목과 매수·매도 방향은 기존 주문에서 이어받으므로 클라이언트가 다시 보내지 않는다.
 * <p>
 * <b>쓰는 곳</b> — {@code PATCH /api/orders/{id}} 요청 본문 → {@code OrderService.modifyOrder}.
 *
 * @param price 새 지정가(pt)
 * @param quantity 새 주문 수량
 */
public record OrderModifyRequest(
        @Positive long price,
        @Min(1) long quantity
) {
}
