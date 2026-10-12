package com.dfkef.footballstock.player.dto;

import com.dfkef.footballstock.player.domain.ListingStatAction;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.util.List;

/**
 * MVP 선수 상장 요청.
 * <p>
 * 관리자는 API-Football 선수 ID와 표시 정보, 몸값(D37 — Transfermarkt 참조 수기)만
 * 입력한다. 최근 2시즌 통계 수집부터 {@code ΣS*}, {@code E[S]₀} 계산까지는
 * {@code ListingService}가 조립한다. 이미 계산한 통계값은 요청으로 받지 않는다.
 * <p>
 * <b>만드는 곳</b> — {@code ListingService.getListingRequest}(관리자 확인 화면용으로 API 정보 + 입력 몸값을 합친다), 또는 관리자가 직접 작성.
 * <br><b>쓰는 곳</b> — {@code POST /api/admin/players/list-player/preview}·{@code POST /api/admin/players/list-player},
 * 수동 상장 요청({@code ManualListingRequest.listingRequest}).
 *
 * @param externalPlayerId API-Football {@code player.id}
 * @param name 선수 이름
 * @param photoUrl API-Football {@code player.photo}
 * @param team 현재 소속팀
 * @param position 표시용 포지션
 * @param marketValueEurK 몸값(천 유로 단위). 최소 10k이며 입력값 그대로 저장한다.
 * @param selectedTeamId 관리자가 선택한 외부 팀 ID. 생략하면 자동 판정하며 요청마다 후보를 재확인한다.
 * @param statDecisions 시즌·팀·대회별 관리자 선택. 생략·null·빈 목록은 선택 없음이다.
 */
public record ListingRequest(
        @Positive long externalPlayerId,
        @NotBlank String name,
        @NotBlank String photoUrl,
        @NotBlank String team,
        @NotBlank String position,
        @Min(10) int marketValueEurK,
        @Positive Long selectedTeamId,
        List<StatDecision> statDecisions
) {
    /** 관리자 선택 목록이 없으면 선택 없음으로 표현한다. */
    public ListingRequest {
        statDecisions = statDecisions == null ? List.of() : statDecisions;
    }

    /** 관리자 선택이 없는 기존 자동·수동 상장 입력. */
    public ListingRequest(long externalPlayerId, String name, String photoUrl,
                          String team, String position, int marketValueEurK) {
        this(externalPlayerId, name, photoUrl, team, position, marketValueEurK, null, List.of());
    }

    /** 소속팀 선택만 있는 기존 상장 입력. 통계 선택은 빈 목록으로 둔다. */
    public ListingRequest(long externalPlayerId, String name, String photoUrl,
                          String team, String position, int marketValueEurK, Long selectedTeamId) {
        this(externalPlayerId, name, photoUrl, team, position, marketValueEurK, selectedTeamId, List.of());
    }

    /**
     * 관리자 요청이 전달하는 시즌·팀·대회별 통계 처리 선택.
     * 일반 상장·미리보기와 수동 상장의 {@code listingRequest}가 같은 형태로 전달한다.
     *
     * @param seasonYear 시즌 시작 연도
     * @param teamId 외부 팀 ID
     * @param leagueId 외부 대회 ID
     * @param action 중립 평점 사용 또는 해당 통계 제외 선택
     */
    public record StatDecision(int seasonYear, long teamId, long leagueId, ListingStatAction action) {
    }
}
