package com.dfkef.footballstock.player.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * MVP 선수 상장 요청.
 * <p>
 * 관리자는 API-Football 선수 ID와 표시 정보, 몸값(D37 — Transfermarkt 참조 수기)만
 * 입력한다. 최근 2시즌 통계 수집부터 {@code ΣS*}, {@code E[S]₀} 계산까지는
 * {@code ListingService}가 조립한다. 이미 계산한 통계값은 요청으로 받지 않는다.
 *
 * @param externalPlayerId API-Football {@code player.id}
 * @param name 선수 이름
 * @param photoUrl API-Football {@code player.photo}
 * @param team 현재 소속팀
 * @param position 표시용 포지션
 * @param marketValueEurM 몸값(백만 유로 단위)
 */
public record ListingRequest(
        @Positive long externalPlayerId,
        @NotBlank String name,
        @NotBlank String photoUrl,
        @NotBlank String team,
        @NotBlank String position,
        @Positive int marketValueEurM
) {
}
