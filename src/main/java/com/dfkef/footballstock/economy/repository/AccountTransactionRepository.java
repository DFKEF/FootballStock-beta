package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountTransactionRepository extends JpaRepository<AccountTransaction, Long> {

    List<AccountTransaction> findByMemberIdOrderByIdDesc(Long memberId);

    // TODO Week 2: 재생 검사기용 전체 스트리밍 조회, 통화량 지표 집계 쿼리 (§3.4)
}
