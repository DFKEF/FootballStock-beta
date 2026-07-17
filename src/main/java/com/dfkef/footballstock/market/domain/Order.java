package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 테이블명 orders — ORDER는 SQL 예약어.
 * 우선순위 키 (price, created_at, id) — 동시각 tie-break까지 명시 (D21).
 * is_open은 DB 생성 컬럼(§5) — Flyway에서 정의, 인덱스 (player_id, side, is_open, price, created_at, id).
 */
@Entity
@Table(name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long memberId;

    @Column(nullable = false)
    private Long playerId;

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
