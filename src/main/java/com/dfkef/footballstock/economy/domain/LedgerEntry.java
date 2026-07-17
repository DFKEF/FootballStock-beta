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
 * append-only 원장 (§4.3) — INSERT만 허용, UPDATE/DELETE는 Flyway의 DB 트리거로 차단.
 * 하나의 경제 사건 = 같은 txn_group_id의 복수 행, 그룹 내 Σcash_delta=0 ∧ Σshare_delta=0 (D24).
 * 금액은 전부 unit (D22).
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
