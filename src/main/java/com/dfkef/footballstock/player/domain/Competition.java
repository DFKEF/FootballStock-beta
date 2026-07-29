package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** API-Football 대회 카탈로그 엔티티. */
@Entity
@Table(name = "competition")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Competition {

    @Id
    @Column(name = "api_football_league_id")
    private Long apiFootballLeagueId;

    @Column(name = "country_name", nullable = false, length = 60)
    private String countryName;

    @Column(nullable = false, length = 100)
    private String name;

    @Builder
    private Competition(Long apiFootballLeagueId, String countryName, String name) {
        this.apiFootballLeagueId = apiFootballLeagueId;
        this.countryName = countryName;
        this.name = name;
    }
}
