package com.dfkef.footballstock.global.auth;

import org.springframework.stereotype.Component;

/**
 * JWT access token만 사용. (refresh/블랙리스트/로테이션은 스코프 아웃)<br>
 * 비밀키·만료시간은 {@code application.yml}에서 주입.
 */
@Component
public class JwtTokenProvider {

    public String createToken(long memberId, String role) {
        // TODO Week 1: JJWT로 발급 — subject=memberId, claim=role, 만료시간
        throw new UnsupportedOperationException("TODO Week 1");
    }

    public boolean validate(String token) {
        // TODO Week 1: 서명·만료 검증
        throw new UnsupportedOperationException("TODO Week 1");
    }

    public long getMemberId(String token) {
        // TODO Week 1
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
