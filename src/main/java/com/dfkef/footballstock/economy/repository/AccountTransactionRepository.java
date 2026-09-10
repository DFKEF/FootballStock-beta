package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** 회원의 잔액 변동 원장과 화면용 집계 결과를 조회하는 저장소. */
public interface AccountTransactionRepository extends JpaRepository<AccountTransaction, Long> {

    /**
     * 회원의 계좌 원장을 최신순으로 조회한다.
     * 선수 참조는 응답 변환에서 사용하므로 같은 쿼리에서 함께 읽는다.
     *
     * @param memberId 조회할 회원 ID
     * @return 최신순 계좌 원장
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
     * 회원의 계좌 원장 중 지정한 사건 종류만 최신순으로 조회한다.
     * 선수 참조는 응답 변환에서 사용하므로 같은 쿼리에서 함께 읽는다.
     *
     * @param memberId 조회할 회원 ID
     * @param reason 조회할 사건 종류
     * @return 지정한 사건 종류의 최신순 계좌 원장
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
     * 회원의 계좌 원장을 사건 종류·현금 방향·시각 범위로 조회한다.
     * <p>
     * {@code cashDirection}은 {@code 1=입금}, {@code -1=출금}, {@code 0=전체}다.
     * 시간 범위는 시작 포함·종료 미포함으로 받아 날짜 경계의 중복과 누락을 막는다.
     *
     * @param memberId 조회할 회원 ID
     * @param reason 사건 종류, 제한하지 않으면 {@code null}
     * @param cashDirection 현금 방향
     * @param fromInclusive 조회 시작 시각(포함), 제한하지 않으면 {@code null}
     * @param toExclusive 조회 종료 시각(미포함), 제한하지 않으면 {@code null}
     * @return 조건에 맞는 최신순 계좌 원장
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
     * 지정 기간에 회원별로 들어온 외부 순지급액을 합산한다.
     * {@code SEED}와 {@code DAILY_BONUS}의 USER 원장만 전달하면 리더보드 분자에서
     * 제외할 금액이 된다.
     *
     * @param memberIdList 집계할 회원 ID
     * @param reasonSet 외부 지급으로 분류할 사건 종류
     * @param fromInclusive 집계 시작 시각(포함)
     * @param toExclusive 집계 종료 시각(미포함)
     * @return 원장 행이 존재하는 회원별 현금 증감 합계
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

    /** 회원의 선수별 누적 배당 집계 한 행. */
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

    /** 리더보드 외부 순지급액 집계 결과 한 행. */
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

    // TODO 3단계: 재생 검사기용 전체 스트리밍 조회, 통화량 지표 집계 쿼리 (§3.4)
}
