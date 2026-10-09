package com.dfkef.footballstock.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 로그인 요청 본문({@code POST /api/auth/login}).
 * <p>
 * <b>쓰는 곳</b> — {@code AuthController.login} → {@code AuthService.login}.
 *
 * @param email 로그인 이메일
 * @param password 평문 비밀번호 — 저장하지 않고 해시와 비교만 한다
 */
public record LoginRequest(
        @NotBlank String email,
        @NotBlank String password
) {
}
