package com.dfkef.footballstock.user.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 로그인 또는 토큰 재발급 결과.
 * <p>
 * <b>만드는 곳</b> — {@code AuthService.login}, {@code AuthService.refresh}(재발급 때는 받은 Refresh Token을 그대로 돌려준다).
 * {@code USER}가 아닌 회원은 {@code refreshToken}이 {@code null}이라 JSON에서 빠진다.
 *
 * @param accessToken API 인증에 사용하는 짧은 수명의 JWT
 * @param refreshToken 일반 회원의 Access Token 재발급에 사용하는 JWT.
 *                     관리자는 발급하지 않아 응답에서 생략된다.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TokenResponse(String accessToken, String refreshToken) {
}
