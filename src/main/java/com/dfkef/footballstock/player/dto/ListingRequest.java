package com.dfkef.footballstock.player.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * MVP 선수 상장 요청.
 * <p>
 * 관리자는 몸값(D37 — Transfermarkt 참조 수기)과 환산을 마친 최근 2시즌의
 * {@code ΣS*}·팀 전체 공식 경기 수를 입력한다. 최종 {@code E[S]₀}는
 * {@code ListingService}가 {@code Es0Calculator}로 계산한다.
 *
 * @param name 선수 이름
 * @param team 현재 소속팀
 * @param position 표시용 포지션
 * @param marketValueEurM 몸값(백만 유로 단위)
 * @param prevSeasonAdjustedSumSMilli 직전 시즌 {@code ΣS* × 1,000}
 * @param prevSeasonTeamGames 직전 시즌 소속팀 전체 공식 경기 수
 * @param prevPrevSeasonAdjustedSumSMilli 지지난 시즌 {@code ΣS* × 1,000}
 * @param prevPrevSeasonTeamGames 지지난 시즌 소속팀 전체 공식 경기 수
 */
public record ListingRequest(
        @NotBlank String name,
        @NotBlank String team,
        @NotBlank String position,
        @Positive int marketValueEurM,
        @PositiveOrZero long prevSeasonAdjustedSumSMilli,
        @Positive int prevSeasonTeamGames,
        @PositiveOrZero long prevPrevSeasonAdjustedSumSMilli,
        @Positive int prevPrevSeasonTeamGames
) {
}
