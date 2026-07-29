package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** API-Football 대회에 부여한 내부 {@link CompetitionType} 분류. */
@Entity
@Table(name = "competition_classification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CompetitionClassification {

    @Id
    @Column(name = "api_football_league_id")
    private Long apiFootballLeagueId;

    @Enumerated(EnumType.STRING)
    @Column(name = "competition_type", nullable = false, length = 30)
    private CompetitionType competitionType;

    @Builder
    private CompetitionClassification(
            Long apiFootballLeagueId,
            CompetitionType competitionType
    ) {
        this.apiFootballLeagueId = apiFootballLeagueId;
        this.competitionType = competitionType;
    }
}
