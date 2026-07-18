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
 * 보유량. {@link com.dfkef.footballstock.user.domain.Wallet}과 정산 쌍이지만
 * "예약·체결의 대상"이라는 이유로 market 패키지에 둔다 (D40).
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

    /** 매도 주문 접수 시 예약된 수량 — {@link #quantity}와 별도 관리 (§4.1). */
    @Column(nullable = false)
    private long lockedQuantity;

    @Version
    private long version;
}
