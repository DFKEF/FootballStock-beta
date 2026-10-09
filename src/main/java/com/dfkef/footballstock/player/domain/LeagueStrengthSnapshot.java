package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 리그 강도 스냅샷(D41) — <b>저장 후 불변, 추가만 한다</b>.
 * <p>
 * 같은 소스와 기준일의 행을 한 묶음으로 저장하고 상장 계산은 최신 묶음에서
 * 해당 리그의 {@code strengthMultiplierMilli}를 읽는다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "league_strength_snapshot",
        uniqueConstraints = @UniqueConstraint(
                columnNames = {"source", "league_id", "source_as_of_date"}))
public class LeagueStrengthSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 강도 소스 키 (예: {@code "OPTA"}). */
    @Column(nullable = false)
    private String source;

    /** API-Football {@code league.id}. */
    @Column(name = "league_id", nullable = false)
    private long leagueId;

    /** CSV를 업로드한 날짜. */
    @Column(name = "source_as_of_date", nullable = false)
    private LocalDate sourceAsOfDate;

    /** 해당 소스 스냅샷 안에서의 리그 순위. */
    @Column(name = "league_rank", nullable = false)
    private int leagueRank;

    /** 소스가 제공한 원점수 × 1,000. */
    @Column(name = "raw_source_score_milli", nullable = false)
    private long rawSourceScoreMilli;

    /** 상장 계산에 사용할 출력 환산율 × 1,000. */
    @Column(name = "strength_multiplier_milli", nullable = false)
    private long strengthMultiplierMilli;

    /** 우리 시스템이 이 행을 가져온 시각. */
    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;

    @Builder
    private LeagueStrengthSnapshot(
            String source,
            long leagueId,
            LocalDate sourceAsOfDate,
            int leagueRank,
            long rawSourceScoreMilli,
            long strengthMultiplierMilli,
            Instant fetchedAt
    ) {
        this.source = source;
        this.leagueId = leagueId;
        this.sourceAsOfDate = sourceAsOfDate;
        this.leagueRank = leagueRank;
        this.rawSourceScoreMilli = rawSourceScoreMilli;
        this.strengthMultiplierMilli = strengthMultiplierMilli;
        this.fetchedAt = fetchedAt;
    }
}
