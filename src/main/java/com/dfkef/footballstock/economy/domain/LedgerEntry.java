package com.dfkef.footballstock.economy.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * append-only 원장 항목 (§4.3). {@code INSERT}만 허용하고 {@code UPDATE}·{@code DELETE}는
 * Flyway가 정의한 DB 트리거로 차단한다.
 * <p>
 * 하나의 경제 사건은 같은 {@link #txnGroupId}를 공유하는 복수 행으로 기록되며,
 * 그 그룹 안에서 {@code Σcash_delta = 0}이고 {@code Σshare_delta = 0}이어야 한다 (D24).
 * 금액은 전부 unit이다 (D22).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LedgerEntry {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String txnGroupId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountType accountType;

    private Long memberId;

    private Long playerId;

    @Column(nullable = false)
    private long cashDelta;

    @Column(nullable = false)
    private long shareDelta;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private LedgerReason reason;

    /** 사건 원본 참조 (trade.id, dividend_payout.id 등). */
    private Long refId;

    @Column(nullable = false)
    private Instant createdAt;
}
