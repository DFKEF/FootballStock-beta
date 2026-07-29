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
 * <b>왜 지우지도 고치지도 않는가:</b> 상장 시점에 확정한 E[S]₀와 배당 단가 D는
 * 그 뒤로 영구 동결된다(D32). 그러면 "무엇으로 그렇게 계산했는가"까지가 종목의
 * 계약에 포함된다. 옛 행을 덮어쓰면 이미 상장된 종목의 근거를 DB에서 다시
 * 짚어볼 수 없게 되므로, 값이 바뀌면 고치지 않고 새 행을 쌓는다. 과거 상장의
 * 근거를 되짚을 때 기준이 되는 값은 {@code fetchedAt}이다 — 그 종목을 상장한
 * 시점에 우리가 실제로 갖고 있던 행이라야 하기 때문이다. 소스가 점수를 확정한
 * 날짜인 {@code sourceAsOfDate}와는 다른 축이다.
 * <p>
 * <b>묶음(vintage)의 단위는 {@code (source, sourceAsOfDate)}다.</b> 소스 하나의
 * 같은 기준일 데이터가 한 묶음이다. {@code fetchedAt}은 묶음을 가르는 데 쓰지
 * 않는다 — 크로스워크가 아직 승인되지 않은 리그를 나중에 같은 기준일 묶음에
 * 덧붙여 임포트할 수 있어서, 한 묶음 안에 수집 시각이 여러 개일 수 있다.
 * <p>
 * <b>읽는 순서가 정해져 있다:</b> ① 그 소스의 가장 최신 묶음을 먼저 고르고
 * → ② 그 묶음 안에서 리그를 찾고 → ③ 없으면 실패시킨다. <b>리그별로 가장 최신
 * 행을 찾아 쓰는 방식은 쓰지 않는다</b> — 새 묶음에서 빠진 리그가 옛 묶음의 값으로
 * 조용히 대체되면, 없는 값을 추측하지 않고 상장을 실패시킨다는 D41이 깨진다.
 * <p>
 * 리그 식별의 정본은 API-Football {@code league.id}이며, 강도 소스가 쓰는 자체
 * 식별자는 임포트 경계에서 변환한다.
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

    /** API-Football {@code statistics[].league.id}. */
    @Column(name = "league_id", nullable = false)
    private long leagueId;

    /** 강도 소스가 이 점수를 확정한 날짜. {@code source}와 함께 묶음을 가른다. */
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

    /** 우리 시스템이 이 행을 가져온 시각 — 행 단위 값이라 묶음 식별에는 쓰지 않는다. */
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
