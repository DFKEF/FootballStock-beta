package com.dfkef.footballstock.user.repository;

import com.dfkef.footballstock.user.domain.Wallet;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface WalletRepository extends JpaRepository<Wallet, Long> {

    /**
     * 잔액을 갱신하는 경로는 항상 이 메서드를 거친다 — {@code SELECT ... FOR UPDATE} (§6.1).
     * 여러 지갑을 동시에 잠글 때는 {@code member_id} 오름차순 잠금 규칙을 지켜야
     * 데드락을 피할 수 있다.
     *
     * @param memberId 잠글 지갑의 소유자 ID
     * @return 잠긴 지갑, 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Wallet> findWithLockByMemberId(Long memberId);
}
