package com.dfkef.footballstock.market.domain;

import com.dfkef.footballstock.global.error.ErrorCode;

/**
 * 주문 변경 전에 확정하는 접수 거절 사유. OrderExecutor가 만들고 OrderService가 처리한다.
 * <p><b>왜 예외가 아니라 값인가</b>: 고정 의도를 "다시 시도할 일"과 "끝낼 일"로 나눠야 하기 때문이다.
 * <p><b>받아서 처리하는 곳</b>: {@code BotOrderService.submitBotSignal}
 * <ul>
 *   <li>패닉: {@code BotDecisionReason.fromRejectionReason}으로 바꿔 REJECTED 사유로 남긴다.</li>
 *   <li>모멘텀: 근거를 PENDING으로 둔다.</li>
 * </ul>
 * <p><b>만드는 곳</b>: {@code OrderExecutor.checkOrderSubmission}.
 */
public enum OrderRejectionReason {
    /** 해당 종목의 봇 거래가 중지됐다. */
    BOT_TRADING_DISABLED,
    /** 주문 가격이 허용 범위를 벗어났다. */
    PRICE_OUT_OF_BAND,
    /** 자신의 반대 주문과 교차한다. */
    SELF_CROSS_ORDER,
    /** 수수료를 포함한 예약액이 고정 예산을 넘는다. */
    FIXED_BUDGET_EXCEEDED,
    /** 가용 현금이 부족하다. */
    INSUFFICIENT_BALANCE,
    /** 가용 주식이 부족하다. */
    INSUFFICIENT_HOLDING;

    /** 기존 가격·자전거래 검증의 오류를 접수 결과로 옮긴다. 다른 오류는 정상 거절로 숨기지 않는다. */
    public static OrderRejectionReason fromErrorCode(ErrorCode errorCode) {
        return switch (errorCode) {
            case PRICE_OUT_OF_BAND -> PRICE_OUT_OF_BAND;
            case SELF_CROSS_ORDER -> SELF_CROSS_ORDER;
            default -> throw new IllegalArgumentException("not an validationResult rejection: " + errorCode);
        };
    }
}
