package com.dfkef.footballstock.market.service;

import org.springframework.stereotype.Component;

/**
 * 접수 검증 (§4.1) — 순수 함수, DB 없이 단위 테스트.
 * 통과 못 하면 BusinessException (PRICE_OUT_OF_BAND / SELF_CROSS_ORDER).
 */
@Component
public class OrderValidator {

    /**
     * D16 가격 밴드 — 지정가는 기준가(직전 체결가, 없으면 상장가)의 ±30% 이내만 접수.
     */
    public void validatePriceBand(long price, long referencePrice) {
        // TODO Week 2
        throw new UnsupportedOperationException("TODO Week 2");
    }

    /**
     * 자기 교차 금지 — 동일 유저의 활성 반대 주문과 겹치면(자기 매수가 ≥ 자기 매도가) 거절.
     * 자기 활성 주문 목록은 호출부(OrderService)가 락 아래에서 조회해 넘긴다.
     */
    public void validateSelfCross(long memberId, long price /* TODO 활성 반대 주문 정보 */) {
        // TODO Week 2
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
