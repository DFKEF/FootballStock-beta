package com.dfkef.footballstock.economy.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 배당 기준일 스냅샷(record date, D23) — FT(경기 종료) 시점의 보유량을 기록한다.
 * <p>
 * 선수 락 아래에서 생성하며, 지급은 오직 이 스냅샷을 기준으로 한다. FT 이후에
 * 매수한 회원은 이번 배당을 받지 못한다(배당락).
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
