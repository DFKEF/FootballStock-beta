package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshotId;
import com.dfkef.footballstock.user.domain.Role;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** 회원별 날짜별 평가·마감 저장, 상위 50명과 기간 조회를 담당한다. */
public interface MemberDailyAssetSnapshotRepository
        extends JpaRepository<MemberDailyAssetSnapshot, MemberDailyAssetSnapshotId> {

    /**
     * 지정한 UTC 날짜의 회원별 평가·마감 총자산을 회원 ID 순서로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code DailyAssetSnapshotService}(오늘 행과 전날 마감 기준 조회).
     *
     * @param snapshotDate 조회할 UTC 마감 날짜
     * @return 회원 ID 오름차순 총자산 스냅샷
     */
    List<MemberDailyAssetSnapshot> findBySnapshotDateOrderByMemberIdAsc(LocalDate snapshotDate);

    /**
     * 지정한 날짜 범위의 회원 총자산을 오래된 날짜부터 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code WalletService}(자산 추이, 기간을 지정한 조회).
     *
     * @param memberId 조회할 회원 ID
     * @param from 시작 날짜(포함)
     * @param to 종료 날짜(포함)
     * @return 날짜 오름차순 총자산 스냅샷
     */
    List<MemberDailyAssetSnapshot>
    findByMemberIdAndClosedAtIsNotNullAndSnapshotDateBetweenOrderBySnapshotDateAsc(
            long memberId,
            LocalDate from,
            LocalDate to
    );

    /**
     * 지정한 날짜 이전의 회원 총자산 전체를 오래된 날짜부터 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code WalletService}(자산 추이, 전체 기간 조회).
     *
     * @param memberId 조회할 회원 ID
     * @param to 종료 날짜(미포함)
     * @return 날짜 오름차순 전체 총자산 스냅샷
     */
    List<MemberDailyAssetSnapshot>
    findByMemberIdAndClosedAtIsNotNullAndSnapshotDateLessThanOrderBySnapshotDateAsc(
            long memberId,
            LocalDate to
    );

    /** 방향성 봇을 포함한 수익률 상위 50명. 동률은 회원 ID 오름차순이다. 호출: {@code LeaderboardService.findTopSnapshots}. */
    List<MemberDailyAssetSnapshot>
    findTop50BySnapshotDateAndLeaderboardEligibleTrueOrderByDailyReturnBpDescMemberIdAsc(LocalDate snapshotDate);

    /** 역할 필터를 먼저 적용한 수익률 상위 50명. 사람 전용 조회에는 Role.USER를 전달한다. 호출: {@code LeaderboardService.findTopSnapshots}. */
    List<MemberDailyAssetSnapshot>
    findTop50BySnapshotDateAndLeaderboardEligibleTrueAndMemberRoleOrderByDailyReturnBpDescMemberIdAsc(
            LocalDate snapshotDate, Role memberRole);

    /** 방향성 봇을 포함한 배당 상위 50명. 동률은 회원 ID 오름차순이다. 호출: {@code LeaderboardService.findTopSnapshots}. */
    List<MemberDailyAssetSnapshot>
    findTop50BySnapshotDateAndLeaderboardEligibleTrueOrderByDailyDividendUnitDescMemberIdAsc(LocalDate snapshotDate);

    /** 역할 필터를 먼저 적용한 배당 상위 50명. 사람 전용 조회에는 Role.USER를 전달한다. 호출: {@code LeaderboardService.findTopSnapshots}. */
    List<MemberDailyAssetSnapshot>
    findTop50BySnapshotDateAndLeaderboardEligibleTrueAndMemberRoleOrderByDailyDividendUnitDescMemberIdAsc(
            LocalDate snapshotDate, Role memberRole);

    /**
     * 내 수익률보다 높거나 동률에서 회원 ID가 앞선 행의 수. member 조인은 하지 않는다.
     * 결과에 1을 더하면 내 순위다. 호출: {@code LeaderboardService.getMyRanking}.
     */
    @Query("""
            SELECT COUNT(snapshot)
            FROM MemberDailyAssetSnapshot snapshot
            WHERE snapshot.snapshotDate = :snapshotDate
              AND snapshot.leaderboardEligible = TRUE
              AND (:includeBots = TRUE OR snapshot.memberRole = :memberRole)
              AND (snapshot.dailyReturnBp > :dailyReturnBp
                   OR (snapshot.dailyReturnBp = :dailyReturnBp AND snapshot.memberId < :memberId))
            """)
    long countAheadByDailyReturn(LocalDate snapshotDate, boolean includeBots, Role memberRole,
                                 long dailyReturnBp, long memberId);

    /**
     * 내 배당보다 높거나 동률에서 회원 ID가 앞선 행의 수. 상위 50명 밖의 순위도 계산한다.
     * 결과에 1을 더하면 내 순위다. 호출: {@code LeaderboardService.getMyRanking}.
     */
    @Query("""
            SELECT COUNT(snapshot)
            FROM MemberDailyAssetSnapshot snapshot
            WHERE snapshot.snapshotDate = :snapshotDate
              AND snapshot.leaderboardEligible = TRUE
              AND (:includeBots = TRUE OR snapshot.memberRole = :memberRole)
              AND (snapshot.dailyDividendUnit > :dailyDividendUnit
                   OR (snapshot.dailyDividendUnit = :dailyDividendUnit AND snapshot.memberId < :memberId))
            """)
    long countAheadByDailyDividend(LocalDate snapshotDate, boolean includeBots, Role memberRole,
                                   long dailyDividendUnit, long memberId);
}
