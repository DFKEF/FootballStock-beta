package com.dfkef.footballstock.user.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 회원가입 요청 본문({@code POST /api/auth/signup}).
 * <p>
 * <b>쓰는 곳</b> — {@code AuthController.signup} → {@code AuthService.signup}.
 * 형식 검증({@code @Email}·길이)은 Controller의 {@code @Valid}가, 중복 검사는 서비스가 한다.
 *
 * @param email 로그인 이메일(최대 255자)
 * @param password 평문 비밀번호 — BCrypt로 해시해 저장한다
 * @param nickname 화면 표시 이름(최대 20자, 중복 불가)
 */
public record SignupRequest(
        @Email @NotBlank @Size(max = 255) String email,
        @NotBlank String password,
        @NotBlank @Size(max = 20) String nickname
) {
}
