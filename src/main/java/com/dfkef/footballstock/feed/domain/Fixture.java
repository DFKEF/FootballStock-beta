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

    /** D36 — MVP는 1000(=1.0) 고정, 킥오프 시 스냅샷. ×1000 고정 스케일. */
    @Column(nullable = false)
    private long difficultyWeightMilli;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FixtureStatus status;
}
