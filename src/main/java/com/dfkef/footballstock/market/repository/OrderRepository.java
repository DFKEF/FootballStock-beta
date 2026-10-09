package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/**
 * 주문 조회와 주문 행 잠금을 담당한다.
 * <p>
 * 조회 메서드는 회원 주문 내역, 자전거래 검사, 호가창, 봇 주문 위생에 사용한다.
 * 잠금 메서드는 취소와 체결이 같은 주문을 동시에 변경하지 못하도록 하며, 호출부는
 * 항상 선수 행을 먼저 잠근 뒤 주문 행을 잠가야 한다(D21).
 */
public interface OrderRepository extends JpaRepository<Order, Long> {

    /** 탈퇴 정리 전에 잠글 활성 주문의 종목을 ID 순으로 조회한다. 호출: {@code AuthService.withdraw}(락 전 대상 수집, 락 뒤 재확인). */
    @Query("select distinct orderEntry.player.id from Order orderEntry where orderEntry.member.id = :memberId "
            + "and orderEntry.status in :statuses order by orderEntry.player.id")
    List<Long> findActivePlayerIds(long memberId, List<OrderStatus> statuses);

    /**
     * 회원이 접수한 모든 주문을 최근 생성 순으로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.getMyOrders}(상태 조건이 없을 때).
     *
     * @param memberId 조회할 회원 ID
     * @return 상태와 관계없이 생성 시각 내림차순으로 정렬된 주문 목록
     */
    @EntityGraph(attributePaths = {"player", "member"})
    List<Order> findByMemberIdOrderByCreatedAtDesc(Long memberId);

    /**
     * 회원이 접수한 주문 중 지정한 상태에 해당하는 주문을 최근 생성 순으로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.getMyOrders}(상태 조건이 있을 때).
     *
     * @param memberId 조회할 회원 ID
     * @param statusList 조회할 주문 상태 목록
     * @return 지정한 상태에 해당하는 주문 목록
     */
    @EntityGraph(attributePaths = {"player", "member"})
    List<Order> findByMemberIdAndStatusInOrderByCreatedAtDesc(
            Long memberId,
            List<OrderStatus> statusList
    );

    /** 선수 정보와 함께 주문 한 건을 조회한다. 호출: {@code OrderService.getOrderById}(관리자 단건 조회). */
    @Query("select o from Order o join fetch o.player join fetch o.member where o.id = :orderId")
    Optional<Order> findWithPlayerById(Long orderId);

    /** 관리자 주문 목록에 표시할 선수 정보를 포함해 최근 주문부터 조회한다. 호출: {@code OrderService.getAllOrders}. */
    @EntityGraph(attributePaths = {"player", "member"})
    @Query("select o from Order o order by o.createdAt desc, o.id desc")
    List<Order> findAllWithPlayerOrderByCreatedAtDesc();

    /**
     * 신규 주문과 교차할 수 있는 본인의 반대편 최우선 호가를 조회한다.
     * <p>
     * 활성 주문만 대상으로 하며, 반대편이 매도면 가장 낮은 가격을, 매수면 가장 높은
     * 가격을 반환한다. {@code OrderService.placeOrder}가 자전거래 가능성을 검사할 때 사용한다.
     *
     * @param memberId 주문자 회원 ID
     * @param playerId 주문 대상 선수 ID
     * @param counterSide 신규 주문의 반대 방향({@code BUY} 또는 {@code SELL})
     * @return 본인의 반대편 최우선 가격, 해당 주문이 없으면 빈 값
     */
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

    /**
     * 주문 취소 전에 잠글 선수 ID만 먼저 조회한다.
     * <p>
     * 호출부는 이 값으로 선수 행을 잠근 뒤 {@link #findWithLockById}로 주문을 잠가
     * 선수 → 주문의 공통 락 순서를 지킨다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.cancelOrder}·{@code modifyOrder}.
     *
     * @param orderId 취소할 주문 ID
     * @return 주문의 선수 ID, 주문이 없으면 빈 값
     */
    @Query("select o.player.id from Order o where o.id = :orderId")
    Optional<Long> findPlayerIdByOrderId(Long orderId);

    /**
     * 주문 한 건을 비관적 쓰기 락과 함께 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.cancelOrder}·{@code modifyOrder}(선수 행을 잠근 뒤).
     *
     * @param orderId 잠글 주문 ID
     * @return 잠긴 주문, 주문이 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :orderId")
    Optional<Order> findWithLockById(Long orderId);

    /**
     * 선택한 주문을 회원·생성 시각·ID 순으로 잠근다.
     * OrderService.cancelOrders가 선수 락을 먼저 잡고 소유자·종목을 검증한다.
     * 종료 주문도 조회해 누락과 구분하며, 예약 해제는 활성 잔량에만 적용한다.
     *
     * @param orderIds 취소 요청에 포함된 주문 ID
     * @return 회원·생성 시각·ID 오름차순의 잠긴 주문
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id in :orderIds order by o.member.id asc, o.createdAt asc, o.id asc")
    List<Order> findWithLockByIdInOrderByMemberIdAscCreatedAtAscIdAsc(List<Long> orderIds);

    /**
     * 봇 한 명이 담당 선수에 낸 활성 주문을 생성 시각·ID 순으로 모두 잠근다.
     * 호출부는 먼저 같은 선수 행을 잠가 매칭·취소와의 순서를 직렬화한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.cancelActiveOrders}(봇 틱의 cancel-replace, TTL 청소).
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

    /**
     * 같은 선수에 걸린 모든 봇 활성 주문을 회원·생성 시각·ID 순으로 잠근다.
     * <p>
     * {@code BotOrderService.cancelActiveBotOrders}가 종목 단위로 봇 주문을 정리할 때 사용한다.
     * 회원 ID 순서를 먼저 고정해 이후 지갑·보유 행도 같은 순서로 잠글 수 있게 한다.
     * <p>
     * {@code cancelActiveBotOrders}는 관리자가 종목 봇 강도를 바꿀 때 {@code ListingService.changeBotIntensity}가 부른다.
     *
     * @param playerId 대상 선수 ID
     * @param activeStatusList 활성 주문 상태 목록
     * @return 회원·생성 시각·ID 오름차순으로 정렬된 잠긴 봇 주문 목록
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select o from Order o
            where o.player.id = :playerId
              and o.member.role = com.dfkef.footballstock.user.domain.Role.BOT
              and o.status in :activeStatusList
            order by o.member.id asc, o.createdAt asc, o.id asc
            """)
    List<Order> findWithLockByPlayerIdAndBotRoleAndStatusInOrderByMemberIdAscCreatedAtAscIdAsc(
            Long playerId,
            List<OrderStatus> activeStatusList
    );

    /**
     * 지정가 안에서 체결할 수 있는 반대편 최우선 주문 한 건을 잠가 조회한다.
     * <p>
     * 반대편이 매도면 {@code price <= limitPrice} 중 낮은 가격부터, 매수면
     * {@code price >= limitPrice} 중 높은 가격부터 찾는다. 같은 가격에서는 생성 시각,
     * 주문 ID 순으로 선택해 가격-시간 우선순위를 고정한다(D21).
     * <p>
     * 매칭 루프가 선택한 주문을 즉시 변경하므로 {@code FOR UPDATE}가 필요하다.
     * 운영 전 {@code (player_id, side, is_open, price, created_at, id)} 인덱스를 타는지
     * {@code EXPLAIN}으로 확인한다(§5).
     * <p>
     * <b>호출하는 곳</b> — {@code MatchingEngine.match}(새 주문의 잔량이 남아 있는 동안 반복).
     *
     * @param playerId 대상 선수 ID
     * @param counterSide 신규 주문의 반대 방향({@code BUY} 또는 {@code SELL})
     * @param limitPrice 신규 주문의 지정가(pt)
     * @return 체결 우선순위가 가장 높은 잠긴 주문, 체결 가능한 주문이 없으면 빈 값
     */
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

    /**
     * 만료 미관리 주문 또는 OFF·은퇴 봇 잔량의 회원·선수 조합을 중복 없이 조회한다 (§7.1b 주문 위생).
     * <p>
     * 주문 행이 아니라 조합을 돌려주는 이유는 취소가 조합 단위로
     * {@code BotOrderService.cancelExpiredBotOrders}에서 한 트랜잭션에 재검증하기 때문이다.
     * {@code NEW}, {@code PARTIALLY_FILLED} 중 OFF·은퇴 주문은 나이와 무관하게,
     * 나머지는 기준 시각 이전 미관리 주문만 포함하며 회원·선수 ID 오름차순으로 정렬한다.
     * <p>
     * 활성 모멘텀·패닉과 연결 관리 주문, 수량 기반 MM 지속 호가·Value 회차 주문은 TTL로 걷지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotOrderCleanupScheduler.tick}(10초마다).
     *
     * @param createdBefore 이 시각보다 먼저 접수된 주문만 TTL 만료로 판단
     * @return 회원·선수 ID 오름차순으로 정렬된 취소 대상 조합
     */
    @Query("""
            select distinct new com.dfkef.footballstock.market.repository.OrderRepository$BotOrderOwner(
                o.member.id, o.player.id)
            from Order o
            where o.member.role = com.dfkef.footballstock.user.domain.Role.BOT
              and o.status in (com.dfkef.footballstock.market.domain.OrderStatus.NEW,
                               com.dfkef.footballstock.market.domain.OrderStatus.PARTIALLY_FILLED)
              and (o.player.botIntensity = com.dfkef.footballstock.player.domain.BotIntensity.OFF
                   or exists (select bot.botId from BotConfig bot where bot.botId = o.member.id
                              and bot.status = com.dfkef.footballstock.bot.domain.BotLifecycleStatus.RETIRED)
                   or (o.createdAt < :createdBefore
                       and not exists (select signal.id from BotOrderSignal signal where signal.orderId = o.id)
                       and not exists (select bot.botId from BotConfig bot where bot.botId = o.member.id
                                       and bot.strategy in (com.dfkef.footballstock.bot.domain.BotStrategyType.MOMENTUM,
                                                        com.dfkef.footballstock.bot.domain.BotStrategyType.PANIC))
              and not exists (
                  select link.orderId from ValueTradingCycleOrder link
                  where link.orderId = o.id
              )
              and not exists (
                  select state.playerId from MarketMakerState state
                  where state.marketMakerId = o.member.id
              )))
            order by o.member.id asc, o.player.id asc
            """)
    List<BotOrderOwner> findExpiredBotOrderOwners(Instant createdBefore);

    /**
     * 한 회원의 주문을 뺀 실제 최우선 반대 호가 가격을 조회한다.
     * <p>
     * 반대편이 매도면 가장 낮은 가격(bestAsk), 매수면 가장 높은 가격(bestBid)이다.
     * Value가 자기 호가를 신호로 쓰지 않도록 본인 주문을 뺀다. 호출부는 선수 행 락을 먼저 잡는다.
     * <p>
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService}(회차 시작·종료 판단).
     *
     * @param playerId 종목 ID
     * @param side 조회할 호가 방향({@code BUY} 또는 {@code SELL})
     * @param excludedMemberId 뺄 회원 ID
     * @return 최우선 가격, 호가가 없으면 빈 값
     */
    @Query(
            value = """
                    SELECT CASE
                               WHEN :side = 'SELL' THEN MIN(o.price)
                               ELSE MAX(o.price)
                           END
                    FROM orders o
                    WHERE o.player_id = :playerId
                          AND o.side = :side
                          AND o.is_open = 1
                          AND o.member_id <> :excludedMemberId
                    """,
            nativeQuery = true
    )
    Optional<Long> findBestPriceExcludingMember(Long playerId, String side, Long excludedMemberId);

    /**
     * 신규 봇 주문의 유효 한도 안에 있는 실제 반대 호가별 잔량을 모두 조회한다.
     * 본인 주문과 잔량 없는 주문을 제외하며, 호출부는 같은 선수 행을 먼저 잠근다.
     * SELL은 낮은 가격, BUY는 높은 가격부터 반환하고 가격 단계 수를 제한하지 않는다.
     * 호출: {@code BotOrderService.prepareNewSignals}, {@code ValueTradingCycleService.submit}.
     */
    @Query(value = """
            SELECT o.side, o.price, SUM(o.remaining_quantity) AS quantity
            FROM orders o
            WHERE o.player_id = :playerId
              AND o.member_id <> :memberId
              AND o.side = :counterSide
              AND o.is_open = 1
              AND o.remaining_quantity > 0
              AND ((:counterSide = 'SELL' AND o.price <= :limitPt)
                   OR (:counterSide = 'BUY' AND o.price >= :limitPt))
            GROUP BY o.side, o.price
            ORDER BY
                CASE WHEN :counterSide = 'SELL' THEN o.price END ASC,
                CASE WHEN :counterSide = 'BUY' THEN o.price END DESC
            """, nativeQuery = true)
    List<OrderBookLevel> findOppositePriceLevels(
            Long playerId, Long memberId, String counterSide, long limitPt);

    /**
     * 선수 한 명의 매수·매도 상위 N개 가격 단계를 함께 조회한다 (§9.1).
     * <p>
     * 쿼리 구현 순서:
     * <ol>
     *   <li>활성 주문만 남긴다.</li>
     *   <li>주문 방향과 가격별로 묶어 {@code remaining_quantity}를 합산한다.</li>
     *   <li>매수는 높은 가격부터, 매도는 낮은 가격부터 방향별 순위를 매긴다.</li>
     *   <li>각 방향에서 N개 가격 단계만 남겨 한 목록으로 반환한다.</li>
     * </ol>
     * 가격 단계는 실제 주문 엔티티가 아니므로 방향·가격·합산 잔량만 담는
     * {@link OrderBookLevel} 프로젝션으로 반환한다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketQueryService.getOrderBook}.
     *
     * @param playerId 조회할 선수 ID
     * @param N 매수·매도에서 각각 조회할 최대 가격 단계 수
     * @return 매수·매도 상위 가격 단계를 합친 목록
     */
    @Query(value = """
            WITH aggregated_level AS (
                SELECT o.side,
                       o.price,
                       SUM(o.remaining_quantity) AS quantity
                FROM orders o
                WHERE o.player_id = :playerId
                  AND o.is_open = 1
                GROUP BY o.side, o.price
            ),
            ranked_level AS (
                SELECT side,
                       price,
                       quantity,
                       ROW_NUMBER() OVER (
                           PARTITION BY side
                           ORDER BY
                               CASE WHEN side = 'BUY' THEN price END DESC,
                               CASE WHEN side = 'SELL' THEN price END ASC
                       ) AS price_rank
                FROM aggregated_level
            )
            SELECT side, price, quantity
            FROM ranked_level
            WHERE price_rank <= :N
            ORDER BY
                CASE WHEN side = 'BUY' THEN price END DESC,
                CASE WHEN side = 'SELL' THEN price END ASC
            """,
            nativeQuery = true)
    List<OrderBookLevel> findTopNByPlayerId(long playerId, long N);

    /** 회원 본인의 주문 한 건을 선수 정보와 함께 조회한다. 다른 회원의 주문이면 빈 값이다. 호출: {@code OrderService.getMyOrderById}. */
    @EntityGraph(attributePaths = "player")
    Optional<Order> findByMemberIdAndId(long memberId, long orderId);

    /** 가격별로 합산된 호가창 한 줄 — {@code findTopNByPlayerId}의 결과 행. {@code getSide()}는 {@code BUY}·{@code SELL} 문자열이다. */
    interface OrderBookLevel {

        String getSide();

        long getPrice();

        long getQuantity();
    }

    /**
     * TTL이 지난 주문을 가진 봇 회원과 대상 선수의 조합.
     *
     * @param memberId 봇 회원 ID
     * @param playerId 주문 대상 선수 ID
     */
    record BotOrderOwner(long memberId, long playerId) {
    }


}
