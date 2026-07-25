package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 시즌별 UEFA 국가계수 스냅샷 (D41) — <b>저장 후 불변</b>.
 * <p>
 * {@code baseYear}는 "평가할 시즌이 시작되기 전에 이미 확정돼 있던 계수"의 기준
 * 연도다(look-ahead 방지 — 예: 2022/23 성적에는 {@code baseYear=2022}를 쓴다).
 * E[S]₀ 산정은 외부 API가 아니라 이 스냅샷만 읽으며, 나중에 최신 계수로 과거를
 * 재계산하지 않는다. 필요한 스냅샷이 없으면 1.0으로 추측하지 않고 상장 계산을
 * 명시적으로 실패시킨다 (D41).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "league_strength_snapshot",
        uniqueConstraints = @UniqueConstraint(columnNames = {"base_year", "association_name"}))
public class LeagueStrengthSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 계수 확정 기준 연도 — {@code 2022}는 2021/22 시즌 종료 시점 확정값. */
    @Column(name = "base_year", nullable = false)
    private int baseYear;

    /** 협회(국가) 이름 — provider 응답 원문 그대로 (예: {@code "England"}). */
    @Column(name = "association_name", nullable = false)
    private String associationName;

    /** 그 연도 협회 순위. 컬럼명이 다른 이유: {@code RANK}는 MySQL 8 예약어(윈도우 함수)다. */
    @Column(name = "association_rank", nullable = false)
    private int rank;

    /** 원본 UEFA 5년 계수 × 1,000 (예: 106.641 → 106641). */
    @Column(nullable = false)
    private long rawCoefficientMilli;

    /** 해당 시즌 UEFA 계수 1위 리그 대비 multiplier × 1,000 — 제곱근·[600, 1000] clamp 후 값. */
    @Column(nullable = false)
    private long strengthMultiplierMilli;

    /** 가져온 provider 키 (예: {@code "RANKINGIUEFA"}). */
    @Column(nullable = false)
    private String source;

    @Column(nullable = false)
    private Instant fetchedAt;

    @Builder
    private LeagueStrengthSnapshot(int baseYear, String associationName, int rank, long rawCoefficientMilli, long strengthMultiplierMilli, String source, Instant fetchedAt) {
        this.baseYear = baseYear;
        this.associationName = associationName;
        this.rank = rank;
        this.rawCoefficientMilli = rawCoefficientMilli;
        this.strengthMultiplierMilli = strengthMultiplierMilli;
        this.source = source;
        this.fetchedAt = fetchedAt;
    }

}
