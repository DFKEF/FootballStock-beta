package com.dfkef.footballstock.market.service;

import org.springframework.stereotype.Component;

/**
 * 주문 접수 검증기 (§4.1) — 순수 함수, DB 없이 단위 테스트 가능.
 * <p>
 * 통과하지 못하면 {@link com.dfkef.footballstock.global.error.BusinessException}을
 * {@code PRICE_OUT_OF_BAND} 또는 {@code SELF_CROSS_ORDER}로 던진다.
 */
@Component
public class OrderValidator {

    /**
     * 가격 밴드를 검증한다 (D16).
     * <p>
     * 지정가는 기준가(직전 체결가, 없으면 상장가)의 ±30% 이내만 접수한다.
     * <p>
     * TODO Week 2: 구현.
     *
     * @param price          접수하려는 지정가
     * @param referencePrice 기준가(직전 체결가 또는 상장가)
     */
    public void validatePriceBand(long price, long referencePrice) {
        throw new UnsupportedOperationException("TODO Week 2");
    }

    /**
     * 자기 교차를 검증한다.
     * <p>
     * 동일 회원의 활성 반대 주문과 겹치면(자기 매수가가 자기 매도가 이상이면) 거절한다.
     * 자기 활성 주문 목록은 호출부({@code OrderService})가 락 아래에서 조회해 넘긴다.
     * <p>
     * TODO Week 2: 시그니처에 활성 반대 주문 정보를 추가하고 구현할 것.
     *
     * @param memberId 주문자 회원 ID
     * @param price    접수하려는 지정가
     */
    public void validateSelfCross(long memberId, long price) {
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
