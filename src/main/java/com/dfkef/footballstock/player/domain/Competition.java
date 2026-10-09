package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * CSV로 관리하는 대회 카탈로그 한 행 — {@code league.id}를 그대로 PK로 쓴다(테이블 {@code competition}).
 * <p>
 * 대회 이름과 데이터 지원 여부는 CSV를 다시 올릴 때 갱신한다. 대회 분류는 {@link CompetitionClassification}에 둔다.
 */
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

    @Column(name = "listing_supported", nullable = false)
    private boolean listingSupported;

    @Column(name = "fixture_supported", nullable = false)
    private boolean fixtureSupported;

    @Builder
    private Competition(
            Long apiFootballLeagueId,
            String countryName,
            String name,
            boolean listingSupported,
            boolean fixtureSupported
    ) {
        this.apiFootballLeagueId = apiFootballLeagueId;
        this.countryName = countryName;
        this.name = name;
        this.listingSupported = listingSupported;
        this.fixtureSupported = fixtureSupported;
    }

    /**
     * CSV에서 읽은 값이 저장된 값과 모두 같은지 확인한다.
     * <p>
     * <b>호출하는 곳</b> — {@code CompetitionCatalogSync.sync}. 같으면 저장하지 않고 갱신 수에도 넣지 않는다.
     *
     * @param countryName CSV의 국가 이름
     * @param name CSV의 대회 이름
     * @param listingSupported CSV의 선수 통계 제공 여부
     * @param fixtureSupported CSV의 경기별 선수 통계 제공 여부
     * @return 네 값이 모두 같으면 {@code true}
     */
    public boolean sameAs(
            String countryName,
            String name,
            boolean listingSupported,
            boolean fixtureSupported
    ) {
        return this.countryName.equals(countryName)
                && this.name.equals(name)
                && this.listingSupported == listingSupported
                && this.fixtureSupported == fixtureSupported;
    }

    /**
     * CSV를 다시 올렸을 때 국가·대회 이름·데이터 지원 여부를 현재 값으로 바꾼다.
     * <p>
     * 대회 번호({@code api_football_league_id})는 PK라 바꾸지 않고, 분류 변경은 {@link CompetitionClassification#changeType}이 맡는다.
     * <b>호출하는 곳</b> — {@code CompetitionCatalogSync.sync}({@link #sameAs}가 {@code false}일 때만).
     *
     * @param countryName CSV의 국가 이름
     * @param name CSV의 대회 이름
     * @param listingSupported CSV의 선수 통계 제공 여부
     * @param fixtureSupported CSV의 경기별 선수 통계 제공 여부
     */
    public void update(
            String countryName,
            String name,
            boolean listingSupported,
            boolean fixtureSupported
    ) {
        this.countryName = countryName;
        this.name = name;
        this.listingSupported = listingSupported;
        this.fixtureSupported = fixtureSupported;
    }
}
