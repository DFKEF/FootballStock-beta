package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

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

    /** 회원이 선수별로 실제 지급받은 배당금 누계를 조회한다. */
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

    interface CumulativeDividend {

        Long getPlayerId();

        Long getCumulativeDividendUnit();
    }

    // TODO 3단계: 재생 검사기용 전체 스트리밍 조회, 통화량 지표 집계 쿼리 (§3.4)
}
