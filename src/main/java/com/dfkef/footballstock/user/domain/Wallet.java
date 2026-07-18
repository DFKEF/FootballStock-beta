package com.dfkef.footballstock.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 지갑 — 금액은 전부 unit이다 ({@code 1pt = 1,000 unit}, D22).
 * <p>
 * 체결 경로는 기본적으로 비관적 락({@code SELECT ... FOR UPDATE})을 쓴다 (§6.1).
 * {@link #version}은 낙관적 락 비교 실험용으로만 존재한다 (§6.3).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Wallet {

    @Id
    private Long memberId;

    /** 즉시 사용 가능한 잔액(unit). */
    @Column(nullable = false)
    private long balance;

    /** 매수 주문 접수 시 예약된 금액(unit) — {@link #balance}와 별도 관리 (§4.1). */
    @Column(nullable = false)
    private long lockedBalance;

    /** 낙관적 락 비교 실험용 (§6.3) — 체결 경로의 기본 락 전략은 아니다. */
    @Version
    private long version;
}
