package com.dfkef.footballstock.economy.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 선수·경기당 배당 정산 확정 기록.
 * {@code UNIQUE(fixture_id, player_id)} 제약이 이중 정산을 막는다 (§5 멱등성).
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"fixture_id", "player_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DividendPayout {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "fixture_id", nullable = false)
    private Long fixtureId;

    @Column(name = "player_id", nullable = false)
    private Long playerId;

    /** 스탯 점수 S의 {@code × 1,000} 고정 스케일 값. */
    @Column(nullable = false)
    private long statScoreMilli;

    /** 주당 배당(unit, 내림 — D22). */
    @Column(nullable = false)
    private long perShareAmount;

    @Column(nullable = false)
    private Instant settledAt;

    @Builder
    private DividendPayout(Long fixtureId, Long playerId, long statScoreMilli,
                           long perShareAmount, Instant settledAt) {
        this.fixtureId = fixtureId;
        this.playerId = playerId;
        this.statScoreMilli = statScoreMilli;
        this.perShareAmount = perShareAmount;
        this.settledAt = settledAt;
    }
}
