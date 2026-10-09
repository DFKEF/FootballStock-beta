package com.dfkef.footballstock.global.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

/**
 * {@link JwtTokenProvider} 스펙 테스트 (TDD RED) — 순수 단위, Spring 없이 검증한다.
 * <p>
 * 검증 규칙 (§10 스택 결정 — access token만):
 * <ul>
 *   <li>발급 토큰의 subject = memberId, claim에 role, 만료 시간(exp) 포함</li>
 *   <li>validate: 정상 토큰 true / 위조·깨진 토큰은 예외가 아니라 false</li>
 *   <li>발급 → 파싱 왕복 시 원래 memberId가 복원된다</li>
 * </ul>
 * JWT 페이로드(가운데 조각)는 서명만 됐지 암호화되진 않으므로, 표준 Base64URL
 * 디코딩만으로 claim 규칙을 라이브러리 무관하게 단언할 수 있다.
 * <p>
 */
class JwtTokenProviderTest {

    private static final String SECRET = Base64.getEncoder().encodeToString(
            "01234567890123456789012345678901".getBytes(StandardCharsets.UTF_8));
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-08-31T00:00:00Z"), ZoneOffset.UTC);

    private final JwtTokenProvider provider =
            new JwtTokenProvider(SECRET, 3_600L, 1_209_600L, CLOCK);

    @Test
    @DisplayName("발급-파싱 왕복: 발급한 토큰에서 원래 memberId가 나온다")
    void issueParseRoundTrip() {
        // given · when
        String token = provider.createAccessToken(42L, "USER");

        // then — 왕복에서 값이 변하면 인증 주체가 바뀌는 것
        assertTrue(provider.validateAccessToken(token));
        assertEquals(42L, provider.getMemberId(token));
    }

    @ParameterizedTest
    @CsvSource({"ACCESS, 3600", "REFRESH, 1209600"})
    @DisplayName("각 토큰은 정확한 발급·만료 시각과 종류를 담고 자기 용도로만 유효하다")
    void payloadContainsSubjectRoleAndExpiry(String tokenType, long ttlSeconds) {
        String token = tokenType.equals("ACCESS")
                ? provider.createAccessToken(42L, "USER")
                : provider.createRefreshToken(42L, "USER");
        Claims claims = Jwts.parser().verifyWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET)))
                .clock(() -> java.util.Date.from(CLOCK.instant())).build().parseSignedClaims(token).getPayload();

        assertEquals("42", claims.getSubject());
        assertEquals("USER", claims.get("role", String.class));
        assertEquals(tokenType, claims.get("tokenType", String.class));
        assertEquals(CLOCK.instant(), claims.getIssuedAt().toInstant());
        assertEquals(CLOCK.instant().plusSeconds(ttlSeconds), claims.getExpiration().toInstant());
        assertEquals(tokenType.equals("ACCESS"), provider.validateAccessToken(token));
        assertEquals(tokenType.equals("REFRESH"), provider.validateRefreshToken(token));

        JwtTokenProvider beforeExpiry = providerAt(CLOCK.instant().plusSeconds(ttlSeconds - 1));
        JwtTokenProvider afterExpiry = providerAt(CLOCK.instant().plusSeconds(ttlSeconds + 1));
        assertEquals(tokenType.equals("ACCESS"), beforeExpiry.validateAccessToken(token));
        assertEquals(tokenType.equals("REFRESH"), beforeExpiry.validateRefreshToken(token));
        assertFalse(afterExpiry.validateAccessToken(token));
        assertFalse(afterExpiry.validateRefreshToken(token));
    }

    @Test
    @DisplayName("위조 검증: 페이로드의 role을 ADMIN으로 바꾸면 서명이 깨져 거부된다")
    void tamperedRoleClaimIsRejected() {
        // given — USER 토큰을 받아 페이로드만 ADMIN으로 바꿔치기 (권한 상승 시도)
        String token = provider.createAccessToken(42L, "USER");
        String[] parts = token.split("\\.");
        String payloadJson = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertTrue(payloadJson.contains("\"role\":\"USER\"")); // 바꿔치기 전제 확인
        String forgedJson = payloadJson.replace("\"role\":\"USER\"", "\"role\":\"ADMIN\"");
        String forgedPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(forgedJson.getBytes(StandardCharsets.UTF_8));
        String forgedToken = parts[0] + "." + forgedPayload + "." + parts[2];

        // when · then — 서명 불일치는 예외 전파가 아니라 false (필터가 401로 변환하기 쉽게)
        assertFalse(provider.validateAccessToken(forgedToken));
    }

    @Test
    @DisplayName("위조 검증: 서명 바이트 하나가 달라져도 거부된다")
    void tamperedSignatureIsRejected() {
        // given — 서명(마지막 조각)의 끝 문자 하나를 뒤집는다
        String token = provider.createAccessToken(7L, "USER");
        // 첫 서명 바이트를 바꾼다. Base64URL 끝의 미사용 비트 변화와 구분한다.
        String[] parts = token.split("\\.");
        byte[] signature = Base64.getUrlDecoder().decode(parts[2]);
        signature[0] ^= 1;
        String forged = parts[0] + "." + parts[1] + "."
                + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);

        // when · then
        assertFalse(provider.validateAccessToken(forged));
    }

    @Test
    @DisplayName("깨진 입력: JWT 형식이 아닌 문자열은 예외 없이 false다")
    void malformedTokenReturnsFalse() {
        // 검증 실패가 예외로 새면 필터 단에서 500이 된다 — 항상 boolean으로 수렴해야 한다
        assertFalse(provider.validateAccessToken("not-a-jwt"));
        assertFalse(provider.validateAccessToken("still.not.a-jwt"));
        assertFalse(provider.validateAccessToken(""));
    }

    @Test
    @DisplayName("role 구분: BOT 토큰의 role claim은 BOT이다 (D9 — 봇도 같은 인증 경로)")
    void botRoleIsPreserved() {
        // given
        String token = provider.createAccessToken(1_001L, "BOT");

        // when
        String payload = new String(
                Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);

        // then — role이 USER로 뭉개지면 D42(봇 보너스 거부) 같은 role 검사가 전부 무력화된다
        assertTrue(payload.contains("\"role\":\"BOT\""), "payload=" + payload);
        assertEquals(1_001L, provider.getMemberId(token));
    }

    @ParameterizedTest
    @CsvSource({"0, USER", "-1, USER", "42, UNKNOWN"})
    void signedTokensWithInvalidIdentityAreRejected(long memberId, String role) {
        assertFalse(provider.validateAccessToken(provider.createAccessToken(memberId, role)));
        assertFalse(provider.validateRefreshToken(provider.createRefreshToken(memberId, role)));
    }

    @ParameterizedTest
    @CsvSource({"0, 1209600", "-1, 1209600", "3600, 0", "3600, -1"})
    void nonPositiveExpirationSettingsAreRejected(long accessTtl, long refreshTtl) {
        assertThrows(IllegalStateException.class, () -> new JwtTokenProvider(SECRET, accessTtl, refreshTtl, CLOCK));
    }

    private JwtTokenProvider providerAt(Instant instant) {
        return new JwtTokenProvider(SECRET, 3_600L, 1_209_600L, Clock.fixed(instant, ZoneOffset.UTC));
    }
}
