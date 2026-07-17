package com.dfkef.footballstock.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 금액은 전부 unit (D22, 1pt = 1,000 unit).
 * lockedBalance = 매수 주문 접수 시 예약된 금액 (§4.1) — balance와 별도 관리.
 * version은 낙관적 락 비교 실험용 (§6.3) — 체결 경로 기본은 비관적 락.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Wallet {

    @Id
    private Long memberId;

    @Column(nullable = false)
    private long balance;

    @Column(nullable = false)
    private long lockedBalance;

    @Version
    private long version;
}
