package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 보유량. lockedQuantity = 매도 주문 접수 시 예약분 (§4.1).
 * wallet과 정산 쌍이지만 "예약·체결의 대상"이라 market 소속 (D40).
 */
@Entity
@IdClass(HoldingId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Holding {

    @Id
    private Long memberId;

    @Id
    private Long playerId;

    @Column(nullable = false)
    private long quantity;

    @Column(nullable = false)
    private long lockedQuantity;

    @Version
    private long version;
}
