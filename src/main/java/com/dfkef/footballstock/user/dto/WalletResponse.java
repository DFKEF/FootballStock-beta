package com.dfkef.footballstock.user.dto;

import java.time.LocalDate;

/**
 * 내 지갑 잔액 응답과, 총자산 추이 응답 타입을 한곳에 모은다.
 * <p>
 * <b>만드는 곳</b> — {@code WalletService.getWallet}(unit → pt 내림 변환). <b>쓰는 곳</b> — {@code GET /api/wallet}.
 * 안쪽 {@link AssetHistoryRange}·{@link AssetHistoryPoint}는 {@code GET /api/wallet/history}가 쓴다.
 *
 * @param balancePt 현재 사용 가능한 잔액(pt)
 * @param lockedBalancePt 주문에 예약된 잔액(pt)
 */
public record WalletResponse(long balancePt, long lockedBalancePt) {

    /** 총자산 추이 조회 기간. {@code WEEK_1}=최근 7일, {@code MONTH_1}=최근 한 달, {@code ALL}=전체. API 기본값은 {@code MONTH_1}. */
    public enum AssetHistoryRange {
        WEEK_1,
        MONTH_1,
        ALL
    }

    /**
     * UTC 하루 마감 총자산 한 점.
     * <p>
     * <b>만드는 곳</b> — {@code WalletService.getAssetHistory}가 {@code MemberDailyAssetSnapshot} 행을 옮겨 담는다.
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
