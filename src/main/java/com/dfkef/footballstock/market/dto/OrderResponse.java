package com.dfkef.footballstock.market.dto;

import java.time.Instant;

/**
 * 주문 내역 화면에 필요한 주문·선수 정보를 한 번에 반환한다.
 * <p>
 * <b>만드는 곳</b> — {@code OrderService.toOrderResponse}. <b>쓰는 곳</b> — {@code OrderController}의 모든 주문 응답.
 *
 * @param orderId 주문 ID
 * @param playerId 주문한 선수 ID
 * @param playerName 선수 이름
 * @param side 매수·매도 방향
 * @param pricePt 지정가(pt)
 * @param quantity 최초 주문 수량
 * @param status 현재 주문 상태
 * @param filledQuantity 누적 체결 수량
 * @param remainingQuantity 미체결 잔량
 * @param createdAt 주문 접수 시각
 * @param memberId 주문자 회원 ID
 * @param nickname 주문자의 현재 닉네임
 * @param feeRateSnapshotBp 주문 접수 당시 수수료율(bp)
 */
public record OrderResponse(
        long orderId,
        long playerId,
        String playerName,
        String side,
        long pricePt,
        long quantity,
        String status,
        long filledQuantity,
        long remainingQuantity,
        Instant createdAt,
        long memberId,
        String nickname,
        int feeRateSnapshotBp
) {
}
