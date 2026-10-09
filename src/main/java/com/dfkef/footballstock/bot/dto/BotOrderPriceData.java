package com.dfkef.footballstock.bot.dto;

/**
 * 신규 주문의 수량 기반 지정가 선택 결과를 담는다.
 * BotOrderPriceCalculator가 만들고 BotOrderService는 Signal JSON에, ValueTradingCycleService는 회차 진단에 사용한다.
 */
public final class BotOrderPriceData {
    private BotOrderPriceData() {
    }

    /**
     * 최초 지정가 하나를 고른 결과와 그 근거. 접수 뒤에도 "왜 이 가격이었나"를 다시 볼 수 있게 남긴다.
     *
     * @param originalLimitPt 전략이 계산한 원래 매수 상한·매도 하한(pt)
     * @param effectiveLimitPt 접수 범위까지 반영한 유효 상한·하한(pt)
     * @param targetQuantity 가격 선택 전에 확정한 주문 수량(주)
     * @param observedQuantity 목표를 채운 가격 단계까지 확인한 전체 잔량(주). 부족하면 한도 안 전체 잔량
     * @param lastRequiredPricePt 목표를 채운 마지막 실제 호가(pt). 부족하면 null
     * @param sufficient 한도 안 실제 반대 잔량으로 목표 수량을 채웠는지 여부
     * @param selectedPricePt 접수 범위로 보정한 신규 지정가(pt)
     */
    public record PriceSelection(
            long originalLimitPt,
            long effectiveLimitPt,
            long targetQuantity,
            long observedQuantity,
            Long lastRequiredPricePt,
            boolean sufficient,
            long selectedPricePt
    ) {
    }
}
