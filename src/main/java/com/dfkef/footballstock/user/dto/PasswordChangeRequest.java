package com.dfkef.footballstock.user.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 비밀번호 변경 요청.
 *
 * @param currentPassword 현재 비밀번호
 * @param newPassword 새 비밀번호
 */
public record PasswordChangeRequest(
        @NotBlank String currentPassword,
        @NotBlank String newPassword
) {
}
