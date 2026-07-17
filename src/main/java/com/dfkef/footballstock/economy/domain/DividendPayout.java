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
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 선수·경기당 배당 정산 확정 기록. UNIQUE(fixture_id, player_id)가 이중 정산 방지 (§5 멱등성). */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"fixtureId", "playerId"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DividendPayout {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long fixtureId;

    @Column(nullable = false)
    private Long playerId;

    /** S × 1000 고정 스케일. */
    @Column(nullable = false)
    private long statScoreMilli;

    /** 주당 배당, unit 내림 (D22). */
    @Column(nullable = false)
    private long perShareAmount;

    @Column(nullable = false)
    private Instant settledAt;
}
