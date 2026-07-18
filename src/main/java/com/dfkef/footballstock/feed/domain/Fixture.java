package com.dfkef.footballstock.feed.domain;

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
 * 공식 클럽 경기 (D36 — EPL·FA컵·EFL컵·유럽대항전 포함, 친선전·국가대표 제외).
 * <p>
 * 킥오프 전에 1X2 odds 원본과 홈·원정 팀별 난이도 가중치 {@code w}를 스냅샷한다 (D36).
 * 결과를 본 뒤 소급 변경하지 않는다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Fixture {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String provider;

    @Column(nullable = false)
    private String externalFixtureId;

    @Column(nullable = false)
    private String competition;

    @Column(nullable = false)
    private String homeTeam;

    @Column(nullable = false)
    private String awayTeam;

    @Column(nullable = false)
    private Instant kickoffAt;

    /** 킥오프 전 1X2 decimal odds — 홈 승. {@code × 1,000} 고정 스케일 (부동소수점 금지, D22). 스냅샷 전엔 null. */
    private Long homeWinOddsMilli;

    /** 킥오프 전 1X2 decimal odds — 무승부. {@code × 1,000} 고정 스케일. */
    private Long drawOddsMilli;

    /** 킥오프 전 1X2 decimal odds — 원정 승. {@code × 1,000} 고정 스케일. */
    private Long awayWinOddsMilli;

    /** 홈팀 난이도 가중치 {@code w × 1,000} (D36 — 범위 [500, 2000]). 스냅샷 전엔 null. */
    private Long homeDifficultyWeightMilli;

    /** 원정팀 난이도 가중치 {@code w × 1,000} (D36). 같은 odds를 원정 관점(승↔패)으로 읽어 계산. */
    private Long awayDifficultyWeightMilli;

    /** odds 출처 — 라이브(API-Football)·리플레이 JSON·관리자 수기·Elo 폴백 (D36). */
    private String oddsSource;

    /** odds·w 스냅샷 시각 — 킥오프 전이어야 한다 (D36 소급 조작 차단). */
    private Instant oddsSnapshottedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FixtureStatus status;
}
