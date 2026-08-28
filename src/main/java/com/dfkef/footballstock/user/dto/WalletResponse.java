package com.dfkef.footballstock.user.dto;

import java.time.LocalDate;

/**
 * 내 지갑과 총자산 추이 조회 응답을 한곳에 모은다.
 *
 * @param balancePt 현재 사용 가능한 잔액(pt)
 * @param lockedBalancePt 주문에 예약된 잔액(pt)
 */
public record WalletResponse(long balancePt, long lockedBalancePt) {

    /** 총자산 추이 조회 기간. */
    public enum AssetHistoryRange {
        WEEK_1,
        MONTH_1,
        ALL
    }

    /**
     * UTC 하루 마감 총자산 한 점.
     *
     * @param snapshotDate 마감 대상 UTC 날짜
     * @param totalAssetUnit 예약분을 포함한 총자산(unit)
     */
    public record AssetHistoryPoint(
            LocalDate snapshotDate,
            long totalAssetUnit
    ) {
    }
}
