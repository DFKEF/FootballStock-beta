package com.dfkef.footballstock.bot.dto;

import com.dfkef.footballstock.bot.domain.MarketMakerOrderBlockReason;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.List;

/** MM 가격표 계산에 사용하는 record 묶음. */
public final class MarketMakerOrderPlanData {

    private MarketMakerOrderPlanData() {
    }

    /**
     * 상장 때 고정하는 가격표 프로필.
     * <p>
     * <b>만드는 곳</b> — {@code MarketMakerOrderPlanCalculator.calculateInitialPriceSettings}(상장), {@code MarketMakerState.priceScheduleSettings}(저장값 복원).
     *
     * @param listingPricePt 최초 좌표 P₀(pt)
     * @param stepQuantity 한 가격 단계의 기본 수량 Q(주)
     * @param halfSpreadPt 반스프레드 H(pt)
     * @param stepPt 가격 단계 Δ(pt)
     */
    public record PriceScheduleSettings(
            long listingPricePt,
            long stepQuantity,
            long halfSpreadPt,
            long stepPt
    ) {
        public PriceScheduleSettings {
            if (listingPricePt <= 0L || stepQuantity <= 0L || halfSpreadPt <= 0L || stepPt <= 0L) {
                throw new IllegalArgumentException("ladder profile values must be positive");
            }
        }

        /** 왕복 가격 차 G = 2H(pt). */
        public long gapPt() {
            return Math.multiplyExact(2L, halfSpreadPt);
        }
    }

    /**
     * 같은 가격으로 합친 가격표 한 단계. 새 주문으로 낼 때는 이 가격·수량이 그대로 지정가 주문 하나가 된다.
     *
     * @param pricePt 지정가(pt)
     * @param quantity 그 가격의 수량(주)
     */
    public record PriceLevel(long pricePt, long quantity) {
    }

    /**
     * 호가창에 이미 걸려 있는 MM 주문 하나. 목록은 우선순위(생성 시각·ID) 순이어야 한다.
     * <p>
     * <b>만드는 곳</b> — {@code MarketMakerOrderManager.snapshot}(잠가 읽은 MM 활성 주문을 옮겨 담는다).
     *
     * @param orderId 주문 ID
     * @param side 방향
     * @param pricePt 지정가(pt)
     * @param remainingQuantity 남은 수량
     * @param reservedUnit 매수 주문의 남은 예약금(unit). 매도는 0
     * @param currentFeeRate 주문의 수수료율 스냅샷이 현재 수수료율과 같은지
     */
    public record ExistingOrder(
            long orderId,
            OrderSide side,
            long pricePt,
            long remainingQuantity,
            long reservedUnit,
            boolean currentFeeRate
    ) {
    }

    /**
     * 계획에 필요한 MM 상태·자산·밴드. 계산기가 DB를 읽지 않도록 필요한 값을 한 번에 담아 넘긴다.
     * <p>
     * <b>만드는 곳</b> — {@code MarketMakerOrderManager.snapshot}(바퀴마다 최신 값으로 새로 만든다).
     *
     * @param profile 가격표 프로필
     * @param netSoldQuantity 순판매량 N
     * @param bandLowerPt 접수 밴드 하한 L
     * @param bandUpperPt 접수 밴드 상한 U
     * @param feeRateBp 현재 수수료율(bp)
     * @param cashUnit MM 전체 현금 = 가용 + 매수 예약(unit)
     * @param sellableQuantity 팔 수 있는 주식 = MM 보유(예약 포함) + 국고 잔량
     * @param externalQuantity 받을 수 있는 외부 주식 = 총발행량 − 국고 − MM 보유
     * @param restingQuoteList 우선순위 순 기존 MM 활성 주문
     */
    public record OrderPlanInput(
            PriceScheduleSettings profile,
            long netSoldQuantity,
            long bandLowerPt,
            long bandUpperPt,
            int feeRateBp,
            long cashUnit,
            long sellableQuantity,
            long externalQuantity,
            List<ExistingOrder> restingQuoteList
    ) {
    }

    /**
     * 정합화 계획.
     * <p>
     * <b>쓰는 곳</b> — {@code MarketMakerOrderManager.manageOrders}(취소 → 국고 이관 → 새 매도·매수 제출 → 공백 원인 기록).
     *
     * @param keepOrderIdList 그대로 둘 기존 주문 ID
     * @param cancelOrderIdList 정상 취소할 기존 주문 ID
     * @param newSellList 가까운 가격부터 낼 새 매도
     * @param newBuyList 가까운 가격부터 낼 새 매수
     * @param sellReason 매도 공백 원인, 없으면 {@code null}
     * @param buyReason 매수 공백 원인, 없으면 {@code null}
     */
    public record OrderUpdatePlan(
            List<Long> keepOrderIdList,
            List<Long> cancelOrderIdList,
            List<PriceLevel> newSellList,
            List<PriceLevel> newBuyList,
            MarketMakerOrderBlockReason sellReason,
            MarketMakerOrderBlockReason buyReason
    ) {
    }
}
