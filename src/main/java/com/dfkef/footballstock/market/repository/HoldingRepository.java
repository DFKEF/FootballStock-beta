package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.HoldingId;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface HoldingRepository extends JpaRepository<Holding, HoldingId> {

    /** 보유량 갱신 경로 — FOR UPDATE. wallet과 함께 잠글 땐 member_id 오름차순 (§6.1 데드락 방지). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Holding> findWithLockByMemberIdAndPlayerId(Long memberId, Long playerId);

    List<Holding> findByMemberId(Long memberId);

    /** 배당 FT 스냅샷(D23) 입력 — 그 시점 보유자 전원 (국고 제외는 서비스에서). */
    List<Holding> findByPlayerIdAndQuantityGreaterThan(Long playerId, long quantity);
}
