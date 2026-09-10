package com.dfkef.footballstock.global.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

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

    @Test
    @DisplayName("페이로드 규칙: subject=memberId, role claim, 만료 시간(exp)이 모두 담긴다")
    void payloadContainsSubjectRoleAndExpiry() {
        // given
        String token = provider.createAccessToken(42L, "USER");

        // when — JWT는 header.payload.signature 3조각. 가운데를 Base64URL 디코딩하면 claim JSON
        String[] parts = token.split("\\.");
        assertEquals(3, parts.length);
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);

        // then — subject에 memberId, role claim, 만료 시간
        assertTrue(payload.contains("\"sub\":\"42\""), "subject must carry memberId, payload=" + payload);
        assertTrue(payload.contains("\"role\":\"USER\""), "role claim missing, payload=" + payload);
        assertTrue(payload.contains("\"exp\""), "expiry claim missing, payload=" + payload);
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
    @DisplayName("위조 검증: 서명 끝 한 글자만 달라져도 거부된다")
    void tamperedSignatureIsRejected() {
        // given — 서명(마지막 조각)의 끝 문자 하나를 뒤집는다
        String token = provider.createAccessToken(7L, "USER");
        char last = token.charAt(token.length() - 1);
        char flipped = (last == 'A') ? 'B' : 'A';
        String forged = token.substring(0, token.length() - 1) + flipped;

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
}
