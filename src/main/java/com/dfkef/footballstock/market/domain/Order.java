package com.dfkef.footballstock.market.domain;

import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import jakarta.persistence.*;

import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 주문. 테이블명은 {@code orders}다 — {@code ORDER}는 SQL 예약어라 쓸 수 없다.
 * <p>
 * 우선순위 키는 {@code (price, created_at, id)}로, 동시각 tie-break까지 명시한다 (D21).
 * {@code is_open}은 DB 생성 컬럼이며(§5, Flyway에서 정의), 인덱스는
 * {@code (player_id, side, is_open, price, created_at, id)}로 잡는다.
 */
@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

//    @Column(nullable = false)
//    private Long memberId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id")
    private Member member;

//    @Column(nullable = false)
//    private Long playerId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private Player player;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderSide side;

    /** pt 정수 (틱 1pt, §3.1). */
    @Column(nullable = false)
    private long price;

    @Column(nullable = false)
    private long quantity;

    @Column(nullable = false)
    private long remainingQuantity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    /** D22 — 접수 시점 수수료율 스냅샷 (basis point, 0.25% = 25). 설정 변경이 기존 주문을 못 깨게. */
    @Column(nullable = false)
    private int feeRateSnapshotBp;

    @Column(nullable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;
}
