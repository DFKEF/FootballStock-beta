package com.dfkef.footballstock.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.market.domain.WatchlistFolder;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.market.repository.WatchlistFolderRepository;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.MemberSettings;
import com.dfkef.footballstock.user.domain.Theme;
import com.dfkef.footballstock.user.domain.ChartType;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.dto.LoginRequest;
import com.dfkef.footballstock.user.dto.MyInfoUpdateRequest;
import com.dfkef.footballstock.user.dto.PasswordChangeRequest;
import com.dfkef.footballstock.user.dto.AuthResponse;
import com.dfkef.footballstock.user.dto.MemberSettingsRequest;
import com.dfkef.footballstock.user.dto.MemberSettingsResponse;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.MemberSettingsRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.List;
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
    private final MemberSettingsRepository memberSettingsRepository = mock(MemberSettingsRepository.class);
    private final WatchlistFolderRepository watchlistFolderRepository = mock(WatchlistFolderRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
    private final AccountTransactionService accountTransactionService =
            mock(AccountTransactionService.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final ProfileImageService profileImageService = mock(ProfileImageService.class);
    private final AuthService service = new AuthService(
            memberRepository,
            memberSettingsRepository,
            mock(HoldingRepository.class),
            mock(OrderRepository.class),
            mock(PlayerRepository.class),
            mock(OrderService.class),
            watchlistFolderRepository,
            walletRepository,
            passwordEncoder,
            jwtTokenProvider,
            accountTransactionService,
            clock,
            profileImageService);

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
        assertEquals("encoded-password", passwordHash);
        verify(passwordEncoder).encode(RAW_PASSWORD);

        // 운영 가입 경로가 같은 회원의 지갑과 기본 폴더를 만든다.
        ArgumentCaptor<Wallet> walletCaptor = ArgumentCaptor.forClass(Wallet.class);
        verify(walletRepository).save(walletCaptor.capture());
        assertEquals(1L, walletCaptor.getValue().getMemberId());
        assertEquals(100_000_000L, walletCaptor.getValue().getBalance());
        assertEquals(0L, walletCaptor.getValue().getLockedBalance());
        ArgumentCaptor<WatchlistFolder> folderCaptor = ArgumentCaptor.forClass(WatchlistFolder.class);
        verify(watchlistFolderRepository).save(folderCaptor.capture());
        assertSame(saved, folderCaptor.getValue().getMember());
        assertEquals("기본", folderCaptor.getValue().getName());
        assertEquals(0, folderCaptor.getValue().getSortOrder());

        // 시드 발행처의 반대 기록까지 검증한다. DB 원자성은 UserFundsIntegrationTest가 담당한다.
        assertCashLedger(null, TransactionReason.SEED, AccountType.BONUS_POOL,
                -100_000_000L, saved, 100_000_000L);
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
    @DisplayName("내 정보 변경은 닉네임을 저장하고 변경된 정보를 반환한다")
    void updatesMyNickname() {
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        ReflectionTestUtils.setField(member, "id", 1L);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));

        AuthResponse.MyInfo response = service.updateMyInfo(1L, new MyInfoUpdateRequest("new-name"));

        assertEquals("new-name", member.getNickname());
        assertEquals("new-name", response.nickname());
        verify(memberRepository).saveAndFlush(member);
    }

    @Test
    @DisplayName("내 닉네임은 그대로 저장할 수 있고 다른 회원의 닉네임은 거절한다")
    void rejectsDuplicateNicknameWithoutChangingMember() {
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        ReflectionTestUtils.setField(member, "id", 1L);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));
        when(memberRepository.existsByNickname("taken")).thenReturn(true);

        assertEquals("gunho", service.updateMyInfo(1L, new MyInfoUpdateRequest("gunho")).nickname());
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.updateMyInfo(1L, new MyInfoUpdateRequest("taken")));

        assertEquals(ErrorCode.DUPLICATE_NICKNAME, exception.getErrorCode());
        assertEquals("gunho", member.getNickname());
        verify(memberRepository, never()).saveAndFlush(any(Member.class));
    }

    @Test
    @DisplayName("기존 회원의 첫 설정 저장 후 조회는 저장한 값을 반환한다")
    void savesAndReadsMemberSettings() {
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));

        MemberSettingsResponse saved = service.updateSettings(1L,
                new MemberSettingsRequest(false, null, null, true, Theme.SYSTEM, ChartType.CANDLE));
        ArgumentCaptor<MemberSettings> captor = ArgumentCaptor.forClass(MemberSettings.class);
        verify(memberSettingsRepository).save(captor.capture());
        when(memberSettingsRepository.findById(1L)).thenReturn(Optional.of(captor.getValue()));

        assertEquals(saved, service.getSettings(1L));
        assertFalse(saved.tradeNotificationEnabled());
        assertTrue(saved.dividendNotificationEnabled());
        assertEquals(Theme.SYSTEM, saved.theme());
    }

    @Test
    @DisplayName("주식이 없는 회원은 탈퇴 시 잔고를 소멸하고 탈퇴 시각을 남긴다")
    void withdrawsMemberAndRemainingCash() {
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        ReflectionTestUtils.setField(member, "id", 1L);
        Wallet wallet = Wallet.createEmpty(1L);
        wallet.deposit(1_000_000L);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));
        when(walletRepository.findWithLockByMemberId(1L)).thenReturn(Optional.of(wallet));

        service.withdraw(1L);

        assertEquals(0L, wallet.getBalance());
        assertEquals(NOW, member.getWithdrawnAt());
        verify(profileImageService).delete(1L);
        assertCashLedger(1L, TransactionReason.ACCOUNT_WITHDRAWAL, AccountType.WITHDRAWAL_SINK,
                1_000_000L, member, -1_000_000L);
    }

    @Test
    void rejectsProfileChangesAfterWithdrawalUnderMemberLock() {
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        ReflectionTestUtils.setField(member, "id", 1L);
        ReflectionTestUtils.setField(member, "withdrawnAt", NOW);
        when(memberRepository.findById(1L)).thenReturn(Optional.of(member));
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));

        assertThrows(BusinessException.class,
                () -> service.updateMyInfo(1L, new MyInfoUpdateRequest("new-name")));
        assertEquals("gunho", member.getNickname());
        verify(memberRepository).findWithLockById(1L);
        verify(memberRepository, never()).saveAndFlush(any(Member.class));
    }

    @Test
    void withdrawalAvoidsExistingAnonymousIdentifiers() {
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        ReflectionTestUtils.setField(member, "id", 1L);
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));
        when(walletRepository.findWithLockByMemberId(1L)).thenReturn(Optional.of(Wallet.createEmpty(1L)));
        when(memberRepository.existsByEmail(any(String.class))).thenReturn(true, false);

        service.withdraw(1L);

        verify(memberRepository, org.mockito.Mockito.atLeast(2)).existsByEmail(any(String.class));
        assertNotEquals("withdrawn-1@deleted.invalid", member.getEmail());
        assertTrue(member.getNickname().length() <= 20);
    }

    @Test
    void rejectsPasswordChangeAfterWithdrawal() {
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        ReflectionTestUtils.setField(member, "withdrawnAt", NOW);
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));

        assertThrows(BusinessException.class,
                () -> service.changePassword(1L, new PasswordChangeRequest("old", "new-password")));
        assertEquals("hashed", member.getPasswordHash());
        verify(passwordEncoder, never()).encode(any(String.class));
    }

    @Test
    void anonymousIdentifiersCannotBeRegisteredOrUsedAsNickname() {
        assertFalse(service.isNicknameAvailable("탈퇴_reserved").available());
        assertThrows(BusinessException.class,
                () -> service.signup(new SignupRequest("reserved@DELETED.INVALID", RAW_PASSWORD, "gunho")));
        assertThrows(BusinessException.class,
                () -> service.signup(new SignupRequest(EMAIL, RAW_PASSWORD, "탈퇴_reserved")));
        Member member = new Member(EMAIL, "hashed", "gunho", Role.USER, NOW);
        when(memberRepository.findWithLockById(1L)).thenReturn(Optional.of(member));
        assertThrows(BusinessException.class,
                () -> service.updateMyInfo(1L, new MyInfoUpdateRequest("탈퇴_reserved")));
        verify(memberRepository, never()).saveAndFlush(any(Member.class));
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

    private void assertCashLedger(Long refId, TransactionReason reason, AccountType counterAccount,
                                  long counterDelta, Member member, long memberDelta) {
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EntryLine>> linesCaptor = ArgumentCaptor.forClass(List.class);
        verify(accountTransactionService).record(org.mockito.ArgumentMatchers.eq(refId), linesCaptor.capture());
        List<EntryLine> lines = linesCaptor.getValue();
        assertEquals(2, lines.size());
        assertTrue(lines.stream().allMatch(line -> line.reason() == reason && line.player() == null
                && line.shareDelta() == 0L));
        assertEquals(0L, lines.stream().mapToLong(EntryLine::cashDelta).sum());
        EntryLine counterLine = lines.stream().filter(line -> line.accountType() == counterAccount)
                .findFirst().orElseThrow();
        assertNull(counterLine.member());
        assertEquals(counterDelta, counterLine.cashDelta());
        EntryLine memberLine = lines.stream().filter(line -> line.accountType() == AccountType.USER)
                .findFirst().orElseThrow();
        assertSame(member, memberLine.member());
        assertEquals(memberDelta, memberLine.cashDelta());
    }
}
