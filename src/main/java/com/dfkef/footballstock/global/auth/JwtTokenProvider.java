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
 * JWT Access Token·Refresh Token을 만들고 검사하는 도구.
 * <p>
 * <b>두 토큰의 차이</b> — 같은 서명 키를 쓰고 {@code tokenType} claim({@code ACCESS}/{@code REFRESH})과 만료 시간만 다르다.
 * <ul>
 *   <li>Access Token: API 인증용. 기본 1시간({@code jwt.access-expiration-seconds}).
 *   <li>Refresh Token: 일반 회원이 Access Token을 다시 받을 때만 쓴다. 기본 14일({@code jwt.refresh-expiration-seconds}).
 * </ul>
 * 종류를 claim으로 가르지 않으면 오래 사는 Refresh Token을 API 인증에 그대로 쓸 수 있게 된다.
 * <p>
 * <b>호출하는 곳</b>
 * <ul>
 *   <li>발급: {@code AuthService}의 로그인·Access Token 재발급
 *   <li>검사: {@link JwtAuthFilter}(Access Token), {@code AuthService} 재발급(Refresh Token)
 * </ul>
 * 서버는 발급한 토큰을 저장하지 않는다. DB 세션·블랙리스트·키 교체는 현재 범위 밖이라 로그아웃은 클라이언트가 토큰을 지우는 것이다.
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

    /**
     * 설정값으로 서명 키와 만료 시간을 준비한다. 비밀키가 비었거나 만료 시간이 0 이하이면 서버 기동을 멈춘다.
     *
     * @param secret Base64로 인코딩된 HMAC 서명 키({@code jwt.secret})
     * @param accessExpirationSeconds Access Token 유효 시간(초). 기본 3600
     * @param refreshExpirationSeconds Refresh Token 유효 시간(초). 기본 1209600(14일)
     * @param clock 발급·만료 시각 계산에 쓰는 주입 시계
     */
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
     * API 인증에 쓰는 Access Token을 발급한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AuthService}: 로그인할 때(모든 역할), Refresh Token으로 재발급할 때.
     *
     * @param memberId 토큰 주체({@code sub})가 될 회원 ID
     * @param role     회원 역할 ({@code USER}/{@code BOT}/{@code ADMIN}) — 필터가 {@code ROLE_역할} 권한으로 바꾼다
     * @return 서명된 JWT 문자열
     */
    public String createAccessToken(long memberId, String role) {
        return createToken(memberId, role, ACCESS_TOKEN, accessExpirationSeconds);
    }

    /**
     * 일반 회원의 Access Token 재발급에 쓸 Refresh Token을 발급한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AuthService} 로그인. 역할에 따라 Refresh Token 없이 Access Token만 주는 경우가 있다.
     *
     * @param memberId 토큰 주체가 될 회원 ID
     * @param role 회원 역할
     * @return 서명된 Refresh JWT
     */
    public String createRefreshToken(long memberId, String role) {
        return createToken(memberId, role, REFRESH_TOKEN, refreshExpirationSeconds);
    }

    /**
     * 두 발급 메서드가 함께 쓰는 실제 발급 로직.
     * <p>
     * {@code sub}=회원 ID, {@code role}, {@code tokenType}, 발급·만료 시각을 담아 서명한다.
     * 시각은 {@code Instant.now()}가 아니라 주입된 {@link Clock}에서 읽는다 — 테스트에서 만료 시점을 재현하기 위해서다.
     */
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
     * API 인증에 쓸 수 있는 Access Token인지 확인한다.
     * <p>
     * <b>호출하는 곳</b> — {@link JwtAuthFilter}가 요청마다 부른다.
     * 서명·만료가 맞아도 {@code tokenType}이 {@code REFRESH}면 {@code false}다.
     *
     * @param token 검증할 JWT 문자열
     * @return 유효한 Access Token이면 {@code true}
     */
    public boolean validateAccessToken(String token) {
        return validate(token, ACCESS_TOKEN);
    }

    /**
     * Refresh Token의 서명·만료·필수 claim과 토큰 종류를 검증한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AuthService}의 Access Token 재발급.
     *
     * @param token 검증할 JWT 문자열
     * @return 유효한 Refresh Token이면 {@code true}
     */
    public boolean validateRefreshToken(String token) {
        return validate(token, REFRESH_TOKEN);
    }

    /**
     * 서명·만료를 확인하고, 필터가 믿고 꺼내 쓸 claim이 올바른 모양인지까지 검사한다.
     * <p>
     * 확인 항목: 회원 ID가 양수, 만료 시각이 있음, {@code role}이 {@code Role} enum 값, {@code tokenType}이 기대한 종류.
     * 하나라도 틀리면 예외 대신 {@code false}를 돌려, 필터가 그 요청을 "로그인하지 않은 요청"으로 흘려보내게 한다.
     */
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
            // 알 수 없는 역할 문자열이면 IllegalArgumentException이 나서 아래 catch가 false를 돌려준다.
            Role.valueOf(role);
            return true;
        } catch (JwtException | IllegalArgumentException exception) {
            return false;
        }
    }

    /**
     * 토큰에서 회원 ID({@code sub})를 꺼낸다. {@link #validateAccessToken} 등 검증을 통과한 토큰에만 호출한다.
     *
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

    /** 서명 키로 토큰을 풀어 claim을 꺼낸다. 만료 판단도 주입된 {@link Clock} 기준이며, 서명·만료가 틀리면 {@code JwtException}이 난다. */
    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(secretKey)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
