package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.market.domain.OrderRejectionReason;

/** 전략의 판단 상태와 주문 근거에 저장하는 사유. DTO·DB·복구에서 같은 타입과 상수 이름을 사용한다. */
public enum BotDecisionReason {
    /** 현재 굴곡 구조가 유효하다. */
    VALID,
    /** 실제 닫힌 봉이 최소 개수보다 적다. */
    INSUFFICIENT_CANDLES,
    /** 확정된 굴곡이 부족하다. */
    INSUFFICIENT_PIVOTS,
    /** 최근 굴곡이 상승·하락 구조를 이루지 않는다. */
    NO_DIRECTION,
    /** 원래 봉 자료의 정정으로 근거가 사라졌다. */
    BASIS_CORRECTED,
    /** 실제 체결가가 유지 경계를 이탈했다. */
    BOUNDARY_CROSSED,
    /** 주문 가격의 기준으로 삼을 실제 체결이 없다. */
    NO_ACTUAL_TRADE,
    /** 현재 체결가가 새 구조의 유지 경계 밖에 있다. */
    CURRENT_OUTSIDE_BOUNDARY,
    /** 같은 방향 활성 주문을 유지하며 새 기회를 소비했다. */
    ACTIVE_ORDER,
    /** 반대 방향의 새 굴곡 구조가 확인됐다. */
    OPPOSITE_STRUCTURE,
    /** 가용 자산으로 주문할 수량이 없다. */
    ZERO_ASSETS,
    /** 새 유효 평점이 기존 평점 주문의 구간을 벗어났다. */
    RATING_BOUNDARY,
    /** 사건 정정으로 공동 주문 근거가 사라졌다. */
    EVENT_CORRECTED,
    /** 같은 틱의 사건 판단을 평점 판단보다 먼저 사용했다. */
    EVENT_PRIORITY,
    /** 새 유효 반대 판단으로 기존 근거를 종료했다. */
    OPPOSITE_SIGNAL,
    /** LOW 틱에서 신규 주문에 참여하지 않았다. */
    NOT_PARTICIPATING,
    /** 같은 방향의 활성 주문 한도에 도달했다. */
    ACTIVE_ORDER_CAP,
    /** 배율 적용 후 주문 수량이 0주다. */
    ZERO_QUANTITY,
    /** 종목이 거래 가능한 상장 상태가 아니다. */
    PLAYER_NOT_LISTED,
    /** 접수 재검증에서 활성 주문 한도에 도달했다. */
    ORDER_LIMIT,
    /** 봇 정지·은퇴로 주문 근거를 종료했다. */
    BOT_STOPPED,
    /** 종목의 봇 거래가 중지돼 접수를 거절했다. */
    BOT_TRADING_DISABLED,
    /** 허용 가격 범위를 벗어나 접수를 거절했다. */
    PRICE_OUT_OF_BAND,
    /** 자신의 반대 주문과 교차해 접수를 거절했다. */
    SELF_CROSS_ORDER,
    /** 수수료 포함 예약액이 고정 예산을 넘었다. */
    FIXED_BUDGET_EXCEEDED,
    /** 접수 시 가용 현금이 부족했다. */
    INSUFFICIENT_BALANCE,
    /** 접수 시 가용 주식이 부족했다. */
    INSUFFICIENT_HOLDING;

    /** BotOrderService가 확정 접수 거절을 주문 근거의 종료 사유로 기록한다. */
    public static BotDecisionReason fromRejectionReason(OrderRejectionReason reason) {
        return switch (reason) {
            case BOT_TRADING_DISABLED -> BOT_TRADING_DISABLED;
            case PRICE_OUT_OF_BAND -> PRICE_OUT_OF_BAND;
            case SELF_CROSS_ORDER -> SELF_CROSS_ORDER;
            case FIXED_BUDGET_EXCEEDED -> FIXED_BUDGET_EXCEEDED;
            case INSUFFICIENT_BALANCE -> INSUFFICIENT_BALANCE;
            case INSUFFICIENT_HOLDING -> INSUFFICIENT_HOLDING;
        };
    }
}
