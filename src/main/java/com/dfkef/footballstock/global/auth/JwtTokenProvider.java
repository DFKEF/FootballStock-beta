package com.dfkef.footballstock.global.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import com.dfkef.footballstock.user.domain.Role;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * JWT Access Token·Refresh Token 발급 및 검증기.
 * <p>
 * 두 토큰은 같은 서명 키를 사용하지만 {@code tokenType} claim과 만료시간을 구분한다.
 * DB 세션·블랙리스트·키 로테이션은 현재 범위에 포함하지 않는다.
 */
@Component
public class JwtTokenProvider {

    private final SecretKey secretKey;
    private static final String TOKEN_TYPE_CLAIM = "tokenType";
    private static final String ACCESS_TOKEN = "ACCESS";
    private static final String REFRESH_TOKEN = "REFRESH";

    private final long accessExpirationSeconds;
    private final long refreshExpirationSeconds;
    private final Clock clock;

    public JwtTokenProvider(
            @Value("${jwt.secret}") String secret,
            @Value("${jwt.access-expiration-seconds:3600}") long accessExpirationSeconds,
            @Value("${jwt.refresh-expiration-seconds:1209600}") long refreshExpirationSeconds,
            Clock clock
    ) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("jwt.secret must be configured");
        }
        if (accessExpirationSeconds <= 0L || refreshExpirationSeconds <= 0L) {
            throw new IllegalStateException("JWT expiration seconds must be positive");
        }

        this.secretKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secret));
        this.accessExpirationSeconds = accessExpirationSeconds;
        this.refreshExpirationSeconds = refreshExpirationSeconds;
        this.clock = clock;
    }

    /**
     * 토큰을 발급한다.
     * <p>
     * @param memberId 토큰 주체가 될 회원 ID
     * @param role     회원 역할 ({@code USER}/{@code BOT}/{@code ADMIN})
     * @return 서명된 JWT 문자열
     */
    public String createAccessToken(long memberId, String role) {
        return createToken(memberId, role, ACCESS_TOKEN, accessExpirationSeconds);
    }

    /**
     * 일반 회원의 Access Token 재발급에 사용할 Refresh Token을 발급한다.
     *
     * @param memberId 토큰 주체가 될 회원 ID
     * @param role 회원 역할
     * @return 서명된 Refresh JWT
     */
    public String createRefreshToken(long memberId, String role) {
        return createToken(memberId, role, REFRESH_TOKEN, refreshExpirationSeconds);
    }

    private String createToken(
            long memberId,
            String role,
            String tokenType,
            long expirationSeconds
    ) {
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plusSeconds(expirationSeconds);

        return Jwts.builder()
                .subject(Long.toString(memberId))
                .claim("role", role)
                .claim(TOKEN_TYPE_CLAIM, tokenType)
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .signWith(secretKey)
                .compact();
    }

    /**
     * 토큰의 서명과 만료를 검증한다.
     * <p>
     * @param token 검증할 JWT 문자열
     * @return 유효하면 {@code true}
     */
    public boolean validateAccessToken(String token) {
        return validate(token, ACCESS_TOKEN);
    }

    /**
     * Refresh Token의 서명·만료·필수 claim과 토큰 종류를 검증한다.
     *
     * @param token 검증할 JWT 문자열
     * @return 유효한 Refresh Token이면 {@code true}
     */
    public boolean validateRefreshToken(String token) {
        return validate(token, REFRESH_TOKEN);
    }

    private boolean validate(String token, String expectedTokenType) {
        try {
            Claims claims = parseClaims(token);
            long memberId = Long.parseLong(claims.getSubject());
            String role = claims.get("role", String.class);
            String tokenType = claims.get(TOKEN_TYPE_CLAIM, String.class);

            // 서명뿐 아니라 필터가 인증 주체로 사용할 필수 claim의 형태까지 검증한다.
            if (memberId <= 0L
                    || claims.getExpiration() == null
                    || role == null
                    || !expectedTokenType.equals(tokenType)) {
                return false;
            }
            Role.valueOf(role);
            return true;
        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * 토큰에서 회원 ID를 추출한다.
     * <p>
     * @param token 검증을 통과한 JWT 문자열
     * @return 토큰 subject에 담긴 회원 ID
     */
    public long getMemberId(String token) {
        return Long.parseLong(parseClaims(token).getSubject());
    }

    /**
     * 토큰에서 Spring Security 권한으로 바꿀 회원 역할을 추출한다.
     *
     * @param token 검증을 통과한 JWT 문자열
     * @return {@code USER}, {@code BOT}, {@code ADMIN} 중 하나
     */
    public String getRole(String token) {
        return parseClaims(token).get("role", String.class);
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
