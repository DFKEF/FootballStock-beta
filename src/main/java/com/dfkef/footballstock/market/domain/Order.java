package com.dfkef.footballstock.market.domain;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import jakarta.persistence.*;

import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 주문. 테이블명은 {@code orders}다 — {@code ORDER}는 SQL 예약어라 쓸 수 없다.
 * <p>
 * 우선순위 키는 {@code (price, created_at, id)}로, 동시각 tie-break까지 명시한다 (D21).
 * {@code is_open}은 DB 생성 컬럼이며(§5, Flyway에서 정의), 인덱스는
 * {@code (player_id, side, is_open, price, created_at, id)}로 잡는다.
 * <p>
 * <b>수명주기</b> — {@code NEW → [PARTIALLY_FILLED]* → FILLED | CANCELLED}. 상태는 {@link #fill}과 {@link #cancel}만 바꾼다.
 * 예약한 돈·주식은 이 엔티티가 아니라 {@code Wallet}·{@code Holding}에 있고, 풀어 주는 일은 {@code OrderService}·{@code TradeSettler}가 한다.
 * <p>
 * <b>만드는 곳</b> — {@code OrderService.placeOrder}(사용자·봇 공통).
 * <b>바꾸는 곳</b> — {@code MatchingEngine.match}(새 주문과 상대 주문 양쪽 체결), {@code OrderService}(취소·수정).
 */
@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderSide side;

    /** pt 정수 (틱 1pt, §3.1). */
    @Column(nullable = false)
    private long price;

    /** 처음 주문한 수량. 체결돼도 바뀌지 않는다. */
    @Column(nullable = false)
    private long quantity;

    /** 아직 체결되지 않은 잔량. 체결마다 줄고 0이면 {@code FILLED}다. 누적 체결량 = quantity − remainingQuantity. */
    @Column(nullable = false)
    private long remainingQuantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    /** D22 — 접수 시점 수수료율 스냅샷 (basis point, 0.25% = 25). 설정 변경이 기존 주문을 못 깨게. */
    @Column(nullable = false)
    private int feeRateSnapshotBp;

    /** 접수 시각(주입된 Clock). 같은 가격이면 먼저 낸 주문이 먼저 체결되는 기준이다(D21). */
    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Builder
    private Order(
            Member member, Player player,
            OrderSide orderSide, long price, long quantity, long remainingQuantity,
            OrderStatus status, int feeRateSnapshotBp, Instant createdAt, Instant updatedAt) {
        this.member = member;
        this.player = player;
        this.side = orderSide;
        this.price = price;
        this.quantity = quantity;
        this.remainingQuantity = remainingQuantity;
        this.status = status;
        this.feeRateSnapshotBp = feeRateSnapshotBp;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }


    /**
     * 체결된 수량만큼 잔량을 줄이고 상태를 옮긴다 — 잔량이 남으면
     * {@link OrderStatus#PARTIALLY_FILLED}, 0이 되면 {@link OrderStatus#FILLED}.
     * <p>
     * 부분·완전 체결을 따로 두지 않는 이유: 수명주기
     * {@code NEW → [PARTIALLY_FILLED]* → FILLED}의 갈림이 잔량 하나로 정해져서,
     * 호출부가 어느 쪽인지 판단하면 그 판단이 두 군데로 흩어진다.
     * <p>
     * 활성 주문({@code NEW}·{@code PARTIALLY_FILLED})만 체결할 수 있다.
     * 체결 수량은 양수이면서 잔량 이하여야 한다.
     * <p>
     * <b>호출하는 곳</b> — {@code MatchingEngine.match}(새 주문과 상대 주문에 같은 수량으로 두 번).
     *
     * @param quantity  이번에 체결된 수량
     * @param updatedAt 갱신 시각 — 호출부가 주입된 {@code Clock}에서 얻어 넘긴다
     *                  ({@code Instant.now()} 직접 호출 금지, §3.5)
     */
    public void fill(long quantity, Instant updatedAt) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("fill quantity must be positive");
        }
        if (status != OrderStatus.NEW && status != OrderStatus.PARTIALLY_FILLED) {
            throw new IllegalStateException("only active orders can be filled. status=" + status);
        }
        if (quantity > remainingQuantity) {
            throw new IllegalArgumentException(
                    "fill quantity exceeds remaining. orderId=" + id
                            + " remaining=" + remainingQuantity + " requested=" + quantity);
        }
        this.remainingQuantity -= quantity;
        this.status = remainingQuantity == 0 ? OrderStatus.FILLED : OrderStatus.PARTIALLY_FILLED;
        this.updatedAt = updatedAt;
    }

    /**
     * 주문을 취소 상태로 옮긴다. 잔량에 걸린 예약 해제는 호출부가 한다 —
     * 지갑·보유는 이 엔티티가 모르는 다른 애그리거트다.
     * <p>
     * 이미 종료 상태({@code FILLED}·{@code CANCELLED})면 거절한다.
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService}(단건 취소·수정·봇 주문 일괄 취소).
     *
     * @param updatedAt 갱신 시각 — 호출부가 주입된 {@code Clock}에서 얻어 넘긴다 (§3.5)
     */
    public void cancel(Instant updatedAt) {
        if (status == OrderStatus.FILLED || status == OrderStatus.CANCELLED) {
            throw new BusinessException(ErrorCode.ORDER_NOT_CANCELABLE);
        }
        this.status = OrderStatus.CANCELLED;
        this.updatedAt = updatedAt;
    }
}
