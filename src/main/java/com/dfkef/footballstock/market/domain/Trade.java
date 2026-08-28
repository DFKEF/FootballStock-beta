package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 체결 — 가격은 항상 maker(먼저 대기하던 주문)의 가격 (§4.2). 최근 체결가 = 시장 가격. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Trade {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long playerId;

    @Column(nullable = false)
    private Long buyOrderId;

    @Column(nullable = false)
    private Long sellOrderId;

    @Column(nullable = false)
    private long price;

    @Column(nullable = false)
    private long quantity;

    @Column(nullable = false)
    private Long buyerId;

    @Column(nullable = false)
    private Long sellerId;

    @Column(nullable = false)
    private long sellerCostBasisUnit;

    @Column(nullable = false)
    private Instant executedAt;

    @Builder
    private Trade(
            Long playerId, Long buyOrderId, Long sellOrderId,
            long price, long quantity,
            Long buyerId, Long sellerId,
            Instant executedAt) {
        this.playerId = playerId;
        this.buyOrderId = buyOrderId;
        this.sellOrderId = sellOrderId;
        this.price = price;
        this.quantity = quantity;
        this.buyerId = buyerId;
        this.sellerId = sellerId;
        this.executedAt = executedAt;
    }

    /** 매도 체결로 보유량에서 차감된 평균 원가(unit)를 기록한다. */
    public void recordSellerCostBasis(long sellerCostBasisUnit) {
        if (sellerCostBasisUnit < 0) {
            throw new IllegalArgumentException("seller cost basis must not be negative");
        }

        this.sellerCostBasisUnit = sellerCostBasisUnit;
    }
}
