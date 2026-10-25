package com.dfkef.footballstock.market.domain;

import com.dfkef.footballstock.user.domain.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원별 UTC 날짜의 총자산과 일일 순위 지표(D18).
 * 오늘 행은 주기적으로 갱신하고, 마감된 과거 행은 바꾸지 않는다.
 * <p>
 * <b>만드는 곳</b> — {@code DailyAssetSnapshotService.refreshToday}, {@code snapshotPreviousDay}.
 * <b>읽는 곳</b> — {@code LeaderboardService}(오늘 지표), {@code DailyAssetSnapshotService}(전날 기준), {@code WalletService}(마감 추이).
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

    /** 마지막 평가·마감 총자산(unit). 현금과 보유 평가액 모두 예약분을 포함한다. */
    @Column(nullable = false)
    private long totalAsset;

    /** 회원 ID와 함께 member(id, role)을 참조한다. 역할은 기존 Role 값을 그대로 저장한다. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role memberRole;

    /** 전날 마감 기준이 있는 일반 회원·방향성 봇만 순위에 참여한다. */
    @Column(nullable = false)
    private boolean leaderboardEligible;

    /** 외부 지급액을 제외한 전날 마감 대비 수익률(bp). 기준이 없으면 null. */
    private Long dailyReturnBp;

    /** 해당 UTC 날짜에 지급받은 배당 합계(unit). 과거 미산정 값은 null. */
    private Long dailyDividendUnit;

    /** 총자산·순위 지표를 함께 평가한 시각. */
    private Instant evaluatedAt;

    /** 마감 시각. null인 오늘 행만 갱신할 수 있다. */
    private Instant closedAt;

    /**
     * 아직 마감하지 않은 날짜별 총자산 행을 만든다.
     * <p>
     * <b>호출하는 곳</b> — {@code DailyAssetSnapshotService.saveEvaluation}(시간별 평가·마감 공통).
     *
     * @param memberId 회원 ID
     * @param memberRole 회원 역할
     * @param snapshotDate 마감 대상 UTC 날짜
     * @param totalAsset 예약분을 포함한 총자산(unit)
     * @return 새 일별 총자산 스냅샷
     */
    public static MemberDailyAssetSnapshot create(
            long memberId,
            Role memberRole,
            LocalDate snapshotDate,
            long totalAsset
    ) {
        MemberDailyAssetSnapshot snapshot = new MemberDailyAssetSnapshot();
        snapshot.memberId = memberId;
        snapshot.memberRole = Objects.requireNonNull(memberRole, "member role required");
        snapshot.snapshotDate = snapshotDate;
        snapshot.totalAsset = totalAsset;
        return snapshot;
    }

    /**
     * 총자산·순위 지표를 같은 평가 시각으로 반영한다. 마감된 행은 갱신하지 않는다.
     * 호출: {@code DailyAssetSnapshotService}.
     *
     * @param totalAsset 예약분을 포함한 총자산(unit)
     * @param leaderboardEligible 순위 참여 여부
     * @param dailyReturnBp 일일 수익률(bp), 기준 없음은 null
     * @param dailyDividendUnit 일일 배당 합계(unit)
     * @param evaluatedAt 평가 시각
     */
    public void updateEvaluation(long totalAsset, boolean leaderboardEligible,
                                 Long dailyReturnBp, long dailyDividendUnit, Instant evaluatedAt) {
        if (closedAt != null) {
            throw new IllegalStateException("closed snapshot cannot be updated. memberId=" + memberId);
        }
        if (leaderboardEligible && dailyReturnBp == null) {
            throw new IllegalArgumentException("eligible snapshot requires a daily return");
        }
        this.totalAsset = totalAsset;
        this.leaderboardEligible = leaderboardEligible;
        this.dailyReturnBp = dailyReturnBp;
        this.dailyDividendUnit = dailyDividendUnit;
        this.evaluatedAt = Objects.requireNonNull(evaluatedAt, "evaluation time required");
    }

    /** 최종 평가가 완료된 행만 마감한다. 재실행으로 기존 마감 시각을 바꾸지 않는다. 호출: {@code DailyAssetSnapshotService.saveEvaluation}(자정 실행). */
    public void close(Instant closedAt) {
        if (this.closedAt != null) {
            return;
        }
        if (evaluatedAt == null) {
            throw new IllegalStateException("snapshot must be evaluated before closing");
        }
        this.closedAt = Objects.requireNonNull(closedAt, "close time required");
    }
}
