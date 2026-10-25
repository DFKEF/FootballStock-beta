package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * {@link AccountTransaction} 저장소 — 회원 계좌 거래 기록 조회와 화면·리더보드용 집계.
 * <p>
 * 저장은 {@code AccountTransactionService.record}의 {@code saveAll}로만 한다. 재생 검사기는 기본 {@code findAll}로 전부 읽는다.
 */
public interface AccountTransactionRepository extends JpaRepository<AccountTransaction, Long> {

    /** UTC 날짜 구간에 같은 회원에게 보너스를 이미 지급했는지 확인한다. 호출: {@code WalletService.claimDailyBonus}. */
    boolean existsByMemberIdAndReasonAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
            long memberId, TransactionReason reason, Instant fromInclusive, Instant toExclusive);

    /** 국고 계좌의 선수별 주식 변동 합계. */
    @Query("""
            select entry.player.id as playerId, sum(entry.shareDelta) as shares
            from AccountTransaction entry
            where entry.accountType = :accountType
              and entry.player.id in :playerIdList
            group by entry.player.id
            """)
    List<TreasuryShares> findShareBalanceByAccountTypeAndPlayerIdIn(
            AccountType accountType, List<Long> playerIdList);

    interface TreasuryShares {
        Long getPlayerId();
        Long getShares();
    }

    /**
     * 회원의 거래 기록을 최신순으로 조회한다. 선수 참조는 응답 변환에서 쓰므로 같은 쿼리에서 함께 읽는다.
     * <p>
     * 현재 운영 코드에서 호출하는 곳은 없다(조회 API는 {@link #findMyTransactions}를 쓴다).
     *
     * @param memberId 조회할 회원 ID
     * @return 최신순 거래 기록
     */
    @Query("""
            SELECT accountEntry
            FROM AccountTransaction accountEntry
            LEFT JOIN FETCH accountEntry.player
            WHERE accountEntry.member.id = :memberId
            ORDER BY accountEntry.id DESC
            """)
    List<AccountTransaction> findByMemberIdOrderByIdDesc(long memberId);

    /**
     * 회원의 거래 기록 중 지정한 사건 종류만 최신순으로 조회한다. 선수 참조를 같은 쿼리에서 함께 읽는다.
     * <p>
     * 현재 운영 코드에서 호출하는 곳은 없다.
     *
     * @param memberId 조회할 회원 ID
     * @param reason 조회할 사건 종류
     * @return 지정한 사건 종류의 최신순 거래 기록
     */
    @Query("""
            SELECT accountEntry
            FROM AccountTransaction accountEntry
            LEFT JOIN FETCH accountEntry.player
            WHERE accountEntry.member.id = :memberId
              AND accountEntry.reason = :reason
            ORDER BY accountEntry.id DESC
            """)
    List<AccountTransaction> findByMemberIdAndReasonOrderByIdDesc(
            long memberId,
            TransactionReason reason
    );

    /**
     * 회원의 거래 기록을 사건 종류·현금 방향·시각 범위로 조회한다.
     * <p>
     * {@code cashDirection}은 {@code 1=입금}, {@code -1=출금}, {@code 0=전체}다. {@code reason}·시각 파라미터가 {@code null}이면
     * 그 조건을 끈다({@code :x IS NULL OR ...}). 시간 범위는 시작 포함·종료 미포함으로 받아 날짜 경계의 중복과 누락을 막는다.
     * <p>
     * <b>호출하는 곳</b> — {@code AccountTransactionService.getMyTransactions}.
     *
     * @param memberId 조회할 회원 ID
     * @param reason 사건 종류, 제한하지 않으면 {@code null}
     * @param cashDirection 현금 방향
     * @param fromInclusive 조회 시작 시각(포함), 제한하지 않으면 {@code null}
     * @param toExclusive 조회 종료 시각(미포함), 제한하지 않으면 {@code null}
     * @return 조건에 맞는 최신순 거래 기록
     */
    @Query("""
            SELECT accountEntry
            FROM AccountTransaction accountEntry
            LEFT JOIN FETCH accountEntry.player
            WHERE accountEntry.member.id = :memberId
              AND (:reason IS NULL OR accountEntry.reason = :reason)
              AND (:cashDirection = 0
                   OR (:cashDirection = 1 AND accountEntry.cashDelta > 0)
                   OR (:cashDirection = -1 AND accountEntry.cashDelta < 0))
              AND (:fromInclusive IS NULL OR accountEntry.createdAt >= :fromInclusive)
              AND (:toExclusive IS NULL OR accountEntry.createdAt < :toExclusive)
            ORDER BY accountEntry.id DESC
            """)
    List<AccountTransaction> findMyTransactions(
            long memberId,
            TransactionReason reason,
            int cashDirection,
            Instant fromInclusive,
            Instant toExclusive
    );

    /**
     * 지정 기간에 회원별로 받은 외부 지급액(시드·보너스 등)을 합산한다.
     * <p>
     * <b>호출하는 곳</b> — {@code DailyAssetSnapshotService}. {@code SEED}·{@code DAILY_BONUS}를 넘기면 "오늘 수익률" 분자에서 빼야 할 금액이 된다.
     * 회원 ID로 거르므로 시스템 계좌 행(회원 없음)은 자연히 빠진다.
     *
     * @param memberIdList 집계할 회원 ID
     * @param reasonSet 외부 지급으로 분류할 사건 종류
     * @param fromInclusive 집계 시작 시각(포함)
     * @param toExclusive 집계 종료 시각(미포함)
     * @return 거래 기록이 있는 회원별 현금 증감 합계(기록이 없는 회원은 행이 없다)
     */
    @Query("""
            SELECT accountEntry.member.id AS memberId,
                   SUM(accountEntry.cashDelta) AS cashDeltaUnit
            FROM AccountTransaction accountEntry
            WHERE accountEntry.member.id IN :memberIdList
              AND accountEntry.reason IN :reasonSet
              AND accountEntry.createdAt >= :fromInclusive
              AND accountEntry.createdAt < :toExclusive
            GROUP BY accountEntry.member.id
            """)
    List<MemberCashDelta> findMemberCashDeltaByReasonInAndCreatedAtBetween(
            List<Long> memberIdList,
            Set<TransactionReason> reasonSet,
            Instant fromInclusive,
            Instant toExclusive
    );

    /**
     * 회원이 지정 선수별로 실제 지급받은 배당금 누계를 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code HoldingQueryService}(보유 종목별 누적 배당 표시). 엔티티를 읽지 않는 네이티브 집계 쿼리다.
     *
     * @param memberId 조회할 회원 ID
     * @param playerIdList 누적 배당을 묶어 볼 내부 선수 ID 목록
     * @return 배당 지급 이력이 있는 선수별 누적액
     */
    @Query(value = """
            SELECT account_entry.player_id AS playerId,
                   SUM(account_entry.cash_delta) AS cumulativeDividendUnit
            FROM account_transaction AS account_entry
            WHERE account_entry.account_type = 'USER'
              AND account_entry.reason = 'DIVIDEND'
              AND account_entry.member_id = :memberId
              AND account_entry.player_id IN (:playerIdList)
            GROUP BY account_entry.player_id
            """, nativeQuery = true)
    List<CumulativeDividend> findCumulativeDividendByMemberIdAndPlayerIdIn(
            long memberId,
            List<Long> playerIdList
    );

    /** 회원의 선수별 누적 배당 집계 한 행. 엔티티가 아니라 쿼리 결과 모양만 정한 인터페이스다. */
    interface CumulativeDividend {

        /**
         * 집계 대상인 내부 선수 ID를 반환한다.
         *
         * @return 내부 선수 ID
         */
        Long getPlayerId();

        /**
         * 해당 선수로 실제 지급된 누적 배당을 반환한다.
         *
         * @return 누적 배당(unit)
         */
        Long getCumulativeDividendUnit();
    }

    /** 리더보드 외부 지급액 집계 결과 한 행. 엔티티가 아니라 쿼리 결과 모양만 정한 인터페이스다. */
    interface MemberCashDelta {

        /**
         * 외부 현금을 지급받은 회원 ID를 반환한다.
         *
         * @return 회원 ID
         */
        Long getMemberId();

        /**
         * 지정 기간의 외부 현금 증감 합계를 반환한다.
         *
         * @return 현금 증감 합계(unit)
         */
        Long getCashDeltaUnit();
    }

    /**
     * 조건을 만족하는 거래 기록 행이 있는 묶음 ID만 페이지 처리한다. 묶음의 최대 ID 내림차순으로
     * 정렬해 동일 시각 사건도 안정적으로 나누며, 총건수는 distinct groupId를 센다.
     * 조건 값이 {@code null}이면 그 조건은 적용하지 않는다. 호출: {@code AccountTransactionService.getReceipts}(1단계).
     */
    @Query(value = """
            select entry.groupId from AccountTransaction entry
            where (:memberId is null or entry.member.id = :memberId)
              and (:playerId is null or entry.player.id = :playerId)
              and (:reason is null or entry.reason = :reason)
              and (:accountType is null or entry.accountType = :accountType)
              and (:fromInclusive is null or entry.createdAt >= :fromInclusive)
              and (:toExclusive is null or entry.createdAt < :toExclusive)
            group by entry.groupId order by max(entry.id) desc
            """, countQuery = """
            select count(distinct entry.groupId) from AccountTransaction entry
            where (:memberId is null or entry.member.id = :memberId)
              and (:playerId is null or entry.player.id = :playerId)
              and (:reason is null or entry.reason = :reason)
              and (:accountType is null or entry.accountType = :accountType)
              and (:fromInclusive is null or entry.createdAt >= :fromInclusive)
              and (:toExclusive is null or entry.createdAt < :toExclusive)
            """)
    Page<String> findReceiptGroupIds(Long memberId, Long playerId,
            TransactionReason reason, AccountType accountType, Instant fromInclusive, Instant toExclusive,
            Pageable pageable);

    /** 확정된 묶음에 대해서만 거래 기록 전체 행·회원·선수를 읽는다. 행 필터나 페이지 제한을 다시 적용하지 않는다. 호출: {@code AccountTransactionService.getReceipts}(2단계). */
    @Query("""
            select entry from AccountTransaction entry
            left join fetch entry.member left join fetch entry.player
            where entry.groupId in :groupIdList order by entry.id asc
            """)
    List<AccountTransaction> findReceiptLines(List<String> groupIdList);

    // TODO 3단계: 재생 검사기용 전체 스트리밍 조회, 통화량 지표 집계 쿼리 (§3.4)
}
