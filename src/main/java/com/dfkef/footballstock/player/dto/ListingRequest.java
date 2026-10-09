package com.dfkef.footballstock.player.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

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
 */
public record ListingRequest(
        @Positive long externalPlayerId,
        @NotBlank String name,
        @NotBlank String photoUrl,
        @NotBlank String team,
        @NotBlank String position,
        @Min(10) int marketValueEurK,
        @Positive Long selectedTeamId
) {
    /** 관리자 선택이 없는 기존 자동·수동 상장 입력. */
    public ListingRequest(long externalPlayerId, String name, String photoUrl,
                          String team, String position, int marketValueEurK) {
        this(externalPlayerId, name, photoUrl, team, position, marketValueEurK, null);
    }
}
