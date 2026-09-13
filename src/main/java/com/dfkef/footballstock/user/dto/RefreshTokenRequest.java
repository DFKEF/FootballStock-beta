package com.dfkef.footballstock.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Access Token을 다시 발급받기 위한 요청.
 *
 * @param refreshToken 일반 회원 로그인 때 발급받은 Refresh JWT
 */
public record RefreshTokenRequest(@NotBlank String refreshToken) {
}
