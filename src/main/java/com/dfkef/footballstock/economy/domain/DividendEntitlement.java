package com.dfkef.footballstock.economy.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * D23 배당 기준일 — FT 시점 보유 스냅샷(record date). 선수 락 아래 생성, 지급은 이 스냅샷 기준.
 * FT 이후 매수자는 이번 배당 없음 (배당락).
 */
@Entity
@IdClass(DividendEntitlementId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DividendEntitlement {

    @Id
    private Long fixtureId;

    @Id
    private Long playerId;

    @Id
    private Long memberId;

    @Column(nullable = false)
    private long quantityAtFt;
}
