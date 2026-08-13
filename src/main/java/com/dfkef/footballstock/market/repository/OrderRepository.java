package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface OrderRepository extends JpaRepository<Order, Long> {

    List<Order> findByMemberIdOrderByCreatedAtDesc(Long memberId);

    @Query(
            value = """
                    SELECT CASE
                               WHEN :counterSide = 'SELL' THEN MIN(o.price)
                               ELSE MAX(o.price)
                           END
                    FROM orders o
                    WHERE o.member_id = :memberId
                          AND o.player_id = :playerId
                          AND o.side = :counterSide
                          AND o.is_open = 1
                    """,
            nativeQuery = true
    )
    Optional<Long> findBestOwnOppositePrice(
            Long memberId,
            Long playerId,
            String counterSide
    );

    @Query("select o.player.id from Order o where o.id = :orderId")
    Optional<Long> findPlayerIdByOrderId(Long orderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :orderId")
    Optional<Order> findWithLockById(Long orderId);

    /**
     * 봇 한 명이 담당 선수에 낸 활성 주문을 생성 시각·ID 순으로 모두 잠근다.
     * 호출부는 먼저 같은 선수 행을 잠가 매칭·취소와의 순서를 직렬화한다.
     *
     * @param memberId 봇 회원 ID
     * @param playerId 담당 선수 ID
     * @param activeStatusList 활성 주문 상태 목록
     * @return 잠긴 활성 주문 목록
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    List<Order> findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
            Long memberId,
            Long playerId,
            List<OrderStatus> activeStatusList
    );

    // 인덱스 (player_id, side, is_open, price, created_at, id)를 타는지 EXPLAIN 확인 (§5)
    @Query(
            value = """
                    SELECT o.*
                    FROM orders o
                    WHERE o.side = :counterSide
                          AND o.player_id = :playerId
                          AND o.is_open = 1
                          AND ((:counterSide = 'SELL' AND o.price <= :limitPrice)
                              OR (:counterSide = 'BUY' AND o.price >= :limitPrice))
                    ORDER BY
                        CASE WHEN :counterSide = 'SELL' THEN o.price END ASC,
                        CASE WHEN :counterSide = 'BUY' THEN o.price END DESC,
                        o.created_at ASC,
                        o.id ASC
                    LIMIT 1
                    FOR UPDATE
                """,
            nativeQuery = true
    )
    Optional<Order> findBestCounterOrderForUpdate(
            Long playerId,
            String counterSide,
            long limitPrice
    );

    // TODO 6단계: 호가창 스냅샷 — (price별 SUM(remaining)) 상위 N (§9.1 orderbook)
}
