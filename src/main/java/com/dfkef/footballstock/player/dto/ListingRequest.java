package com.dfkef.footballstock.player.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

/**
 * MVP는 관리자가 몸값(D37 — Transfermarkt 참조 수기)과 E[S]₀ 산정 입력을 직접 넣는다.
 * TODO Week 1: 과거 2시즌 스탯 입력 필드 (Es0Calculator 시그니처 확정 후) — 지금은 산정값 직접 입력.
 */
public record ListingRequest(
        @NotBlank String name,
        @NotBlank String team,
        @NotBlank String position,
        @Positive int marketValueEurM,
        @Positive long es0BaselineMilli
) {
}
