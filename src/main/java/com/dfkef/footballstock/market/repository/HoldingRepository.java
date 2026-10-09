package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.HoldingId;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * 회원별 종목 보유량({@link Holding}) 저장소.
 * <p>
 * 보유량을 고칠 때는 {@link #findWithLockByMemberIdAndPlayerId}로 잠근 뒤 고친다. 나머지 조회 메서드는 락을 잡지 않는다.
 */
public interface HoldingRepository extends JpaRepository<Holding, HoldingId> {

    /** 탈퇴 직전 현재 보유·예약 주식 존재 여부만 읽어 관리 엔티티의 오래된 값을 피한다. 호출: {@code AuthService.withdraw}. */
    @Query(value = "SELECT COUNT(*) > 0 FROM holding WHERE member_id = :memberId "
            + "AND quantity + locked_quantity > 0", nativeQuery = true)
    boolean hasShares(long memberId);

    /** 여러 회원의 전체 보유량을 예약분과 함께 한 번에 읽는다. 관리자 총자산 조회에 쓴다. 호출: {@code PortfolioValuationService.totalAssetUnits}. */
    List<Holding> findByMemberIdIn(List<Long> memberIdList);

    /**
     * 보유량 갱신 경로 — {@code SELECT ... FOR UPDATE}. wallet과 함께 잠글 때는
     * {@code member_id} 오름차순으로 잠가야 데드락을 피한다 (§6.1).
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService}(매도 예약·취소 해제), {@code TradeSettler.settle}(체결 정산).
     *
     * @param memberId 보유자 회원 ID
     * @param playerId 대상 선수 ID
     * @return 잠긴 보유 행, 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Holding> findWithLockByMemberIdAndPlayerId(Long memberId, Long playerId);

    /** 회원의 보유 행 전체를 락 없이 읽는다(다 팔아 수량 0인 행 포함). 호출: {@code HoldingQueryService.getMyHoldings}, {@code PortfolioValuationService.totalAssetUnit}. */
    List<Holding> findByMemberId(Long memberId);

    /**
     * 여러 봇의 담당 선수 보유량을 한 번에 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotContextFactory.loadTickSnapshot}(틱마다 봇 재고를 한 번에 조회).
     *
     * @param memberIdList 봇 회원 ID 목록
     * @param playerIdList 담당 선수 ID 목록
     * @return 두 ID 목록에 포함되는 보유 행
     */
    List<Holding> findByMemberIdInAndPlayerIdIn(
            List<Long> memberIdList,
            List<Long> playerIdList
    );

    /**
     * 경기 종료 순간의 보유 수량을 저장할 때만 사용하는 조회다.
     *
     * <p>반환된 각 보유 행에서 {@code quantity + lockedQuantity}를 계산해
     * {@code DividendEntitlement.quantityAtFt}로 저장한다. 매도 주문에 예약된 수량도
     * 아직 판매자의 소유이므로 배당 대상에 포함한다.</p>
     *
     * <p>배당금을 지급하는 {@code DividendService.settle()}에서는 이 메서드를 사용하지
     * 않는다. 경기 종료 후 보유량이 달라질 수 있으므로, 이미 저장한
     * {@code quantityAtFt}를 사용한다.</p>
     *
     * <p><b>호출하는 곳</b> — {@code DividendService.onFullTime}.</p>
     *
     * @param playerId 대상 선수 ID
     * @return 총보유량({@code quantity + lockedQuantity})이 양수인 보유 행 목록
     */
    @Query("select h from Holding h where h.playerId = :playerId and h.quantity + h.lockedQuantity > 0")
    List<Holding> findHoldersForDividendSnapshot(Long playerId);
}
