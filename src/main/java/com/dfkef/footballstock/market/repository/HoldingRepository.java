package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.HoldingId;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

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
     * <p>
     * 기준은 <b>{@code quantity + lockedQuantity}</b>다. 예약(lockedQuantity)은
     * 소유권 이전이 아니라 매도 주문에 잠근 것뿐이므로, FT 시점의 주인은 여전히
     * 그 회원이다 — {@code quantity}만 세면 전량을 매도 호가에 올려둔 보유자가
     * 배당에서 통째로 빠지는 버그가 된다. 스냅샷 수량도 두 값의 합으로 기록한다.
     *
     * @param playerId 대상 선수 ID
     * @return 총보유량({@code quantity + lockedQuantity})이 양수인 보유 행 목록
     */
    @Query("select h from Holding h where h.playerId = :playerId and h.quantity + h.lockedQuantity > 0")
    List<Holding> findHoldersForDividendSnapshot(Long playerId);
}
