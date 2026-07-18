package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.HoldingId;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface HoldingRepository extends JpaRepository<Holding, HoldingId> {

    /**
     * 보유량 갱신 경로 — {@code SELECT ... FOR UPDATE}. wallet과 함께 잠글 때는
     * {@code member_id} 오름차순으로 잠가야 데드락을 피한다 (§6.1).
     *
     * @param memberId 보유자 회원 ID
     * @param playerId 대상 선수 ID
     * @return 잠긴 보유 행, 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Holding> findWithLockByMemberIdAndPlayerId(Long memberId, Long playerId);

    List<Holding> findByMemberId(Long memberId);

    /**
     * 배당 FT 스냅샷(D23)의 입력 — 그 시점에 보유량이 있는 회원 전원을 반환한다.
     * 국고(TREASURY) 제외는 이 쿼리가 아니라 호출부 서비스에서 처리한다.
     *
     * @param playerId 대상 선수 ID
     * @param quantity 이 수량을 초과하는 보유만 포함 (보통 0)
     * @return 보유자 목록
     */
    List<Holding> findByPlayerIdAndQuantityGreaterThan(Long playerId, long quantity);
}
