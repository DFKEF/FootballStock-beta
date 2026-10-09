package com.dfkef.footballstock.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 비밀번호 변경 요청.
 * <p>
 * <b>쓰는 곳</b> — {@code PATCH /api/auth/password} → {@code AuthService.changePassword}. 현재 비밀번호가 틀리면 {@code LOGIN_FAILED}.
 *
 * @param currentPassword 현재 비밀번호
 * @param newPassword 새 비밀번호
 */
public record PasswordChangeRequest(
        @NotBlank String currentPassword,
        @NotBlank String newPassword
) {
}
