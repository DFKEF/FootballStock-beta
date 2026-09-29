package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원별 UTC 하루 마감 총자산(D18).
 * 같은 날짜의 값을 갱신하지 않고 하루에 한 행만 추가한다.
 * <p>
 * <b>만드는 곳</b> — {@code DailyAssetSnapshotService.snapshotPreviousDay}(매일 UTC 0시, 직전 날짜분).
 * <b>읽는 곳</b> — {@code LeaderboardService}(전날 마감값 = 오늘 수익률의 기준), {@code WalletService}(자산 추이).
 */
@Entity
@IdClass(MemberDailyAssetSnapshotId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MemberDailyAssetSnapshot {

    @Id
    private Long memberId;

    @Id
    private LocalDate snapshotDate;

    /** 그날 마감 총자산(unit) — 현금과 보유 평가액 모두 예약분을 포함한다({@code PortfolioValuationService.totalAssetUnit}). */
    @Column(nullable = false)
    private long totalAsset;

    /**
     * 하루 마감 총자산 행을 만든다.
     * <p>
     * <b>호출하는 곳</b> — {@code DailyAssetSnapshotService.snapshotPreviousDay}.
     *
     * @param memberId 회원 ID
     * @param snapshotDate 마감 대상 UTC 날짜
     * @param totalAsset 예약분을 포함한 총자산(unit)
     * @return 새 일별 총자산 스냅샷
     */
    public static MemberDailyAssetSnapshot create(
            long memberId,
            LocalDate snapshotDate,
            long totalAsset
    ) {
        MemberDailyAssetSnapshot snapshot = new MemberDailyAssetSnapshot();
        snapshot.memberId = memberId;
        snapshot.snapshotDate = snapshotDate;
        snapshot.totalAsset = totalAsset;
        return snapshot;
    }
}
