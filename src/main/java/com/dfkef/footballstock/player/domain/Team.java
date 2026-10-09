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
 * API-Football 팀 카탈로그 — {@link Competition}과 같은 패턴(외부 ID가 곧 PK).
 * <p>
 * 국가대표 여부와 확인된 현재 정규리그를 팀 단위로 공유한다. 선수 시즌 통계에는 클럽 조각과
 * 국가대표 조각이 섞여 오는데(케인 2023/24 응답에 England 3개 대회), 어느 쪽인지를
 * 팀 이름이나 대회 국가명으로 추측하면 깨진다 — UEFA 대회도 country가 {@code "World"}이고,
 * 선수 국적 비교는 이중국적·연령별 대표팀에서 틀린다. 팀 자체의 속성으로 판정해야 한다.
 * <p>
 * 행은 전체 팀을 미리 임포트하지 않고 <b>선수 통계에 등장한 팀만</b> 필요할 때
 * {@code /teams?id} 조회로 채운다. 여러 선수가 같은 팀을 공유하므로 한 번 채우면 재사용된다.
 * 경기 상대 팀은 담지 않는다 — 상대 팀의 {@code national}은 아무도 묻지 않는다.
 * <p>
 * <b>만드는 곳·읽는 곳</b> — {@code ListingService}의 조각 필터와 {@code APIbasedSyncService}의 소속 동기화.
 * 현재 리그는 상장·동기화에서 갱신하고 {@code PlayerService}의 선수 응답과 리그 목록에서 읽는다.
 */
@Entity
@Table(name = "team")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Team {

    @Id
    @Column(name = "api_football_team_id")
    private Long apiFootballTeamId;

    /** 운영 중 행을 눈으로 식별하기 위한 값 — 계산에는 쓰지 않는다. */
    @Column(nullable = false, length = 100)
    private String name;

    /** 팀 로고 이미지 URL. 공급자가 주지 않으면 {@code null}이다. */
    @Column(name = "logo_img_url", length = 255)
    private String logoImgUrl;

    /**
     * 국가대표팀 여부. {@code true}면 그 팀의 시즌 조각은 E[S]₀ 산정에서 통째로 제외한다.
     * <p>
     * 이 판정은 <b>평점 검증보다 먼저</b> 일어나야 한다 — 순서가 뒤집히면 제외될
     * 조각의 평점 결측이 상장을 실패시킨다.
     */
    @Column(nullable = false)
    private boolean national;

    /** 확인된 현재 정규리그 번호. 미확인 팀은 null이며 대회 이름은 Competition에서 읽는다. */
    @Column(name = "current_league_id")
    private Long currentLeagueId;

    /** 상장·소속 동기화에서 확인한 정규리그를 반영한다. 미확인 결과로 기존 값을 지우지 않는다. */
    public void updateCurrentLeague(Long currentLeagueId) {
        if (currentLeagueId != null) {
            this.currentLeagueId = currentLeagueId;
        }
    }

    @Builder
    private Team(Long apiFootballTeamId, String name, String logoImgUrl, boolean national) {
        this.apiFootballTeamId = apiFootballTeamId;
        this.name = name;
        this.logoImgUrl = logoImgUrl;
        this.national = national;
    }
}
