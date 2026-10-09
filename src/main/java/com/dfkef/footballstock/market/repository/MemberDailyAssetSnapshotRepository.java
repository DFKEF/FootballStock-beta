package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshotId;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** 회원별 일일 마감 총자산 저장과 기간 조회를 담당한다. */
public interface MemberDailyAssetSnapshotRepository
        extends JpaRepository<MemberDailyAssetSnapshot, MemberDailyAssetSnapshotId> {

    /**
     * 지정한 UTC 날짜의 회원별 마감 총자산을 회원 ID 순서로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code LeaderboardService.getLeaderboard}(전날 날짜로 조회해 오늘 수익률의 기준값으로 쓴다).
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
    findByMemberIdAndSnapshotDateBetweenOrderBySnapshotDateAsc(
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
    findByMemberIdAndSnapshotDateLessThanOrderBySnapshotDateAsc(
            long memberId,
            LocalDate to
    );

    /**
     * 이미 마감된 회원을 조회해 같은 날짜의 스냅샷을 갱신하지 않도록 한다.
     * <p>
     * <b>호출하는 곳</b> — {@code DailyAssetSnapshotService.snapshotPreviousDay}(재실행 때 이미 적재한 회원을 건너뛴다).
     *
     * @param snapshotDate 마감 대상 UTC 날짜
     * @return 해당 날짜에 이미 저장된 회원 ID
     */
    @Query("""
            SELECT snapshot.memberId
            FROM MemberDailyAssetSnapshot snapshot
            WHERE snapshot.snapshotDate = :snapshotDate
            """)
    Set<Long> findMemberIdSetBySnapshotDate(LocalDate snapshotDate);
}
