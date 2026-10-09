package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.OrderSide;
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
     * 경계값(정확히 ±30%)은 접수한다. 밴드는 {@link #priceBand}의 정수 계산을 쓴다.
     * <b>호출하는 곳</b> — {@code OrderService.placeOrder}.
     *
     * @param price          접수하려는 지정가
     * @param referencePrice 기준가(직전 체결가 또는 상장가)
     */
    public void validatePriceBand(long price, long referencePrice) {
        PriceBand priceBand = priceBand(referencePrice);
        if(price < priceBand.lowerPt() || price > priceBand.upperPt()) {
            throw new BusinessException(ErrorCode.PRICE_OUT_OF_BAND);
        }
    }

    /**
     * 기준가의 ±30% 접수 밴드를 정수 pt로 구한다 (D16).
     * <p>
     * 하한은 {@code ceil(기준가 × 7 ÷ 10)}, 상한은 {@code floor(기준가 × 13 ÷ 10)}이다. 경계값은 접수한다.
     * 주문 접수 검증과 MM·Value의 미리 계산이 같은 값을 쓰도록 이 메서드 하나로 계산한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #validatePriceBand}, {@code OrderExecutor.priceBand}.
     *
     * @param referencePrice 기준가(직전 체결가 또는 상장가)
     * @return 접수 가능한 하한·상한(pt)
     */
    public PriceBand priceBand(long referencePrice) {
        return new PriceBand(
                Math.ceilDiv(Math.multiplyExact(referencePrice, 7L), 10L),
                Math.floorDiv(Math.multiplyExact(referencePrice, 13L), 10L));
    }

    /**
     * 주문 접수 밴드.
     *
     * @param lowerPt 접수 가능한 최저 지정가(pt, 포함)
     * @param upperPt 접수 가능한 최고 지정가(pt, 포함)
     */
    public record PriceBand(long lowerPt, long upperPt) {
    }

    /**
     * 자기 교차를 검증한다.
     * <p>
     * 동일 회원의 활성 반대 주문과 겹치면(자기 매수가가 자기 매도가 이상이면) 거절한다.
     * 겹침 판정은 경계 하나 비교라 최우선가 한 건만 있으면 되고, 그 조회는
     * 호출부({@code OrderService})가 락 아래에서 해 넘긴다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.placeOrder}.
     *
     * @param side                접수하려는 주문 방향
     * @param price               접수하려는 지정가
     * @param bestOwnOppositePrice 같은 회원·같은 종목의 활성 반대 주문 중 최우선가 —
     *                            {@code BUY} 접수면 내 최저 매도가, {@code SELL} 접수면
     *                            내 최고 매수가. 그런 주문이 없으면 {@code null}.
     *                            시장 전체 최우선 호가가 아니라 <b>내 주문</b>만의 값이다
     */
    public void validateSelfCross(OrderSide side, long price, Long bestOwnOppositePrice) {
        if(bestOwnOppositePrice == null) {
            return;
        }

        if((side == OrderSide.BUY && price >= bestOwnOppositePrice)
            || (side == OrderSide.SELL && price <= bestOwnOppositePrice)) {
            throw new BusinessException(ErrorCode.SELF_CROSS_ORDER);
        }
    }
}
