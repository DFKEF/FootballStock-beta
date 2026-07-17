package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Wallet;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface WalletRepository extends JpaRepository<Wallet, Long> {

    /** 잔액 갱신 경로는 항상 이걸로 — SELECT ... FOR UPDATE (§6.1). member_id 오름차순 잠금 규칙 준수. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Wallet> findWithLockByMemberId(Long memberId);
}
