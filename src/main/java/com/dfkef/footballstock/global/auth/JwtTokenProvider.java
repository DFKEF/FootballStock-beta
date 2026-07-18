package com.dfkef.footballstock.global.auth;

import org.springframework.stereotype.Component;

/**
 * JWT access token 발급·검증기.
 * <p>
 * Access token만 사용한다 — refresh token·블랙리스트·키 로테이션은 스코프 아웃 (§10).
 * 비밀키·만료시간은 {@code application.yml}에서 주입한다.
 */
@Component
public class JwtTokenProvider {

    /**
     * 토큰을 발급한다.
     * <p>
     * TODO Week 1: JJWT로 발급 — subject에 memberId, claim에 role, 만료시간을 담는다.
     *
     * @param memberId 토큰 주체가 될 회원 ID
     * @param role     회원 역할 ({@code USER}/{@code BOT}/{@code ADMIN})
     * @return 서명된 JWT 문자열
     */
    public String createToken(long memberId, String role) {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    /**
     * 토큰의 서명과 만료를 검증한다.
     * <p>
     * TODO Week 1: 구현.
     *
     * @param token 검증할 JWT 문자열
     * @return 유효하면 {@code true}
     */
    public boolean validate(String token) {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    /**
     * 토큰에서 회원 ID를 추출한다.
     * <p>
     * TODO Week 1: 구현.
     *
     * @param token 검증을 통과한 JWT 문자열
     * @return 토큰 subject에 담긴 회원 ID
     */
    public long getMemberId(String token) {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
