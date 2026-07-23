package com.dfkef.footballstock.player.domain;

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
 * 종목(선수) 마스터.
 * <p>
 * 이 행이 종목 직렬화의 락 대상이다 (D21/D39) — 체결·취소·배당 스냅샷 전부
 * 이 행을 {@code SELECT ... FOR UPDATE}로 잠근 뒤 진행한다.
 * {@link #es0BaselineMilli}·{@link #dividendUnit}은 상장 시 1회 고정되며
 * 이후 절대 갱신하지 않는다 (D3/D11).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Player {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String team;

    /** 표시용 메타데이터 — 클린시트 판정은 이 값이 아니라 경기별 라인업 포지션으로 한다 (D33). */
    @Column(nullable = false, length = 20)
    private String position;

    @Column(nullable = false)
    private int marketValueEurM;

    /** 상장가(pt, 호가 단위) — {@code 몸값(€M) × 100} (§3.2). */
    @Column(nullable = false)
    private long listingPrice;

    @Column(nullable = false)
    private long totalShares;

    /** 기대 기준선 {@code E[S]₀ × 1,000} 고정 스케일 (부동소수점 금지, D22). 하한은 {@code 0.5}(=500) (D26). */
    @Column(nullable = false)
    private long es0BaselineMilli;

    /** 배당 단가 D(unit 정밀도, D22) — {@code 상장가 × 0.2% ÷ E[S]₀}. */
    @Column(nullable = false)
    private long dividendUnit;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private BotIntensity botIntensity;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PlayerStatus status;

    @Column(nullable = false)
    private Instant listedAt;
}
