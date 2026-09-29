package com.dfkef.footballstock.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.market.repository.WatchlistFolderRepository;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.dto.LoginRequest;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * {@link AuthService#signup}·{@link AuthService#login} 스펙 테스트 (TDD RED).
 * <p>
 * 테스트 전용 운영 메서드에 의존하던 중복 {@code AuthServiceTest}는 제거하고, 이 파일에
 * 가입 검증·저장 규칙 (§3.1), 중복 이메일/닉네임, 로그인 실패(LOGIN_FAILED)를 보관한다.
 */
class AuthServiceSpecTest {

    private static final Instant NOW = Instant.parse("2026-07-23T09:00:00Z");
    private static final String EMAIL = "gunho@example.com";
    private static final String RAW_PASSWORD = "plain-password-123";

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final WatchlistFolderRepository watchlistFolderRepository = mock(WatchlistFolderRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
    private final AccountTransactionService accountTransactionService =
            mock(AccountTransactionService.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final AuthService service = new AuthService(
            memberRepository,
            watchlistFolderRepository,
            walletRepository,
            passwordEncoder,
            jwtTokenProvider,
            accountTransactionService,
            clock);

    /** 중복 검사가 exists 계열이든 findByEmail이든 같은 결과가 나오도록 둘 다 스텁한다. */
    private void givenNoDuplicates() {
        when(memberRepository.existsByEmail(EMAIL)).thenReturn(false);
        when(memberRepository.existsByNickname("gunho")).thenReturn(false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(passwordEncoder.encode(RAW_PASSWORD)).thenReturn("encoded-password");
        when(memberRepository.saveAndFlush(any(Member.class))).thenAnswer(invocation -> {
            Member member = invocation.getArgument(0);
            ReflectionTestUtils.setField(member, "id", 1L);
            return member;
        });
    }

    @Test
    @DisplayName("가입 저장 규칙: role=USER, createdAt=주입 Clock, 비밀번호는 평문 그대로 저장 금지")
    void signupPersistsMemberWithRules() {
        // given
        givenNoDuplicates();

        // when
        service.signup(new SignupRequest(EMAIL, RAW_PASSWORD, "gunho"));

        // then
        ArgumentCaptor<Member> captor = ArgumentCaptor.forClass(Member.class);
        verify(memberRepository).saveAndFlush(captor.capture());
        Member saved = captor.getValue();
        assertEquals(EMAIL, saved.getEmail());
        assertEquals("gunho", saved.getNickname());
        // 가입 경로로 만들어지는 회원은 항상 USER — 봇·관리자는 별도 시드 경로 (D9)
        assertEquals(Role.USER, saved.getRole());
        // §3.5/§6.4: Instant.now() 직접 호출 금지 — 주입된 Clock의 시각이어야 한다
        assertEquals(NOW, saved.getCreatedAt());
        // 평문 비밀번호가 그대로 저장되면 안 된다 (DOMAIN-MODEL-MAP §2 A — passwordHash)
        String passwordHash = saved.getPasswordHash();
        assertNotNull(passwordHash);
        assertFalse(passwordHash.isBlank());
        assertNotEquals(RAW_PASSWORD, passwordHash);
    }

    @Test
    @DisplayName("중복 이메일: DUPLICATE_EMAIL 예외, 저장은 일어나지 않는다")
    void duplicateEmailRejected() {
        // given — 같은 이메일의 기존 회원
        Member existing = new Member(EMAIL, "hashed", "someone", Role.USER, NOW);
        when(memberRepository.existsByEmail(EMAIL)).thenReturn(true);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(existing));
        when(memberRepository.existsByNickname("gunho")).thenReturn(false);

        // when · then
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.signup(new SignupRequest(EMAIL, RAW_PASSWORD, "gunho")));
        assertEquals(ErrorCode.DUPLICATE_EMAIL, ex.getErrorCode());
        // 예외로 끝났으면 회원도, 지갑도 만들어지면 안 된다 (@Transactional 롤백 대상)
        verify(memberRepository, never()).saveAndFlush(any(Member.class));
    }

    @Test
    @DisplayName("중복 닉네임: 예외로 거부되고 저장은 일어나지 않는다 (nickname UNIQUE)")
    void duplicateNicknameRejected() {
        // given — 이메일은 새것, 닉네임만 이미 사용 중
        when(memberRepository.existsByEmail(EMAIL)).thenReturn(false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(memberRepository.existsByNickname("gunho")).thenReturn(true);

        // when · then
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.signup(new SignupRequest(EMAIL, RAW_PASSWORD, "gunho")));
        assertEquals(ErrorCode.DUPLICATE_NICKNAME, ex.getErrorCode());
        verify(memberRepository, never()).saveAndFlush(any(Member.class));
    }

    @Test
    @DisplayName("닉네임 중복 확인은 저장소 존재 여부를 반대로 반환한다")
    void checksNicknameAvailability() {
        when(memberRepository.existsByNickname("available")).thenReturn(false);
        when(memberRepository.existsByNickname("taken")).thenReturn(true);

        assertTrue(service.isNicknameAvailable("available").available());
        assertFalse(service.isNicknameAvailable("taken").available());
    }

    @Test
    @DisplayName("로그인 실패 — 없는 이메일: LOGIN_FAILED (이메일 존재 여부를 구분해 알려주지 않는다)")
    void loginUnknownEmailFails() {
        // given
        when(memberRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        // when · then — "이메일 없음"과 "비밀번호 틀림"을 같은 코드로 답해야 계정 탐색을 막는다
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.login(new LoginRequest("nobody@example.com", RAW_PASSWORD)));
        assertEquals(ErrorCode.LOGIN_FAILED, ex.getErrorCode());
        // 런타임 노출 문자열은 영어 (ErrorCode 계약 — code가 분기 기준, message는 개발자용)
        assertEquals("Invalid email or password", ex.getMessage());
    }

    @Test
    @DisplayName("로그인 실패 — 비밀번호 불일치: LOGIN_FAILED")
    void loginWrongPasswordFails() {
        // given — 저장된 해시는 올바른 비밀번호의 해시라고 가정하고, 다른 비밀번호로 시도
        Member member = new Member(EMAIL, "ENCODED(correct-password)", "gunho", Role.USER, NOW);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        when(passwordEncoder.matches(
                "totally-wrong-password", member.getPasswordHash())).thenReturn(false);

        // when · then
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.login(new LoginRequest(EMAIL, "totally-wrong-password")));
        assertEquals(ErrorCode.LOGIN_FAILED, ex.getErrorCode());
        assertEquals("Invalid email or password", ex.getMessage());
    }
}
