package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.WatchlistFolder;
import com.dfkef.footballstock.market.repository.WatchlistFolderRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.AuthResponse;
import com.dfkef.footballstock.user.dto.LoginRequest;
import com.dfkef.footballstock.user.dto.PasswordChangeRequest;
import com.dfkef.footballstock.user.dto.RefreshTokenRequest;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.dto.TokenResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import jakarta.validation.constraints.Email;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원가입·로그인·Access Token 재발급·내 정보·비밀번호 변경을 조립하는 서비스.
 * <p>
 * <b>호출하는 곳</b> — {@code AuthController}.
 * <p>
 * <b>핵심 규칙</b>
 * <ul>
 *   <li>가입 한 번에 회원·지갑·기본 관심 폴더·시드머니 거래 기록이 한 트랜잭션으로 생긴다.
 *   <li>로그인 실패는 "이메일 없음"과 "비밀번호 틀림"을 같은 오류로 돌려 가입 여부를 숨긴다.
 *   <li>Refresh Token은 {@code USER}에게만 발급하고, 재발급 때도 지금 {@code USER}인지 DB로 다시 확인한다.
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AuthService {

    private static final String DEFAULT_WATCHLIST_FOLDER_NAME = "기본";
    private static final long SEED_MONEY_PT = 100_000L;

    private final MemberRepository memberRepository;
    private final WatchlistFolderRepository watchlistFolderRepository;
    private final WalletRepository walletRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AccountTransactionService accountTransactionService;
    private final Clock clock;

    /**
     * 일반 회원 가입 — 회원·지갑·기본 관심 폴더를 만들고 시드머니 100,000pt를 지급한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>이메일·닉네임 중복 검사 → {@code DUPLICATE_EMAIL}/{@code DUPLICATE_NICKNAME}
     *   <li>비밀번호를 BCrypt로 해시하고 {@code Member}({@code role=USER}, {@code createdAt}은 주입된 {@link Clock})를 저장한다.
     *       {@code saveAndFlush}로 바로 INSERT해, 동시에 들어온 같은 이메일·닉네임의 UNIQUE 위반을 {@code DUPLICATE_MEMBER}로 바꾼다
     *   <li>빈 {@code Wallet}을 만들고 시드머니를 입금한다
     *   <li>기본 관심 종목 폴더를 만든다({@code name=기본}, {@code sortOrder=0})
     *   <li>시드머니 이동을 거래 기록으로 남긴다 — {@code BONUS_POOL} −시드, {@code USER} +시드, {@code reason=SEED} (§4.3).
     *       지갑 입금과 거래 기록이 같은 트랜잭션이라 한쪽만 남는 일이 없다
     * </ol>
     *
     * @param request 이메일·비밀번호·닉네임
     */
    @Transactional
    public void signup(SignupRequest request) {
        // 이메일과 닉네임 UNIQUE 위반을 저장 전에 API 오류 코드로 바꾼다.
        if (memberRepository.existsByEmail(request.email())) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        if (memberRepository.existsByNickname(request.nickname())) {
            throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
        }

        // 평문 비밀번호를 BCrypt로 바꾸고 일반 회원 계정을 저장한다.
        String passwordHash = passwordEncoder.encode(request.password());
        Member member = new Member(
                request.email(),
                passwordHash,
                request.nickname(),
                Role.USER,
                clock.instant());
        try {
            // 동시에 가입한 요청도 DB UNIQUE 제약에서 잡아 500 대신 409로 응답한다.
            memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ErrorCode.DUPLICATE_MEMBER);
        }

        // 회원별 지갑과 기본 관심 폴더를 같은 가입 트랜잭션에서 만든다.
        Wallet wallet = Wallet.createEmpty(member.getId());
        long seedMoneyUnit = Money.ptToUnit(SEED_MONEY_PT);
        wallet.deposit(seedMoneyUnit);
        walletRepository.save(wallet);
        watchlistFolderRepository.save(WatchlistFolder.builder()
                .member(member)
                .name(DEFAULT_WATCHLIST_FOLDER_NAME)
                .sortOrder(0)
                .build());

        // 시드머니 이동을 BONUS_POOL −시드, USER +시드 두 줄(합계 0)의 거래 기록으로 남긴다. 원인 참조(refId)는 없다.
        accountTransactionService.record(null, List.of(
                new EntryLine(
                        TransactionReason.SEED,
                        AccountType.BONUS_POOL,
                        null,
                        null,
                        -seedMoneyUnit,
                        0L),
                new EntryLine(
                        TransactionReason.SEED,
                        AccountType.USER,
                        member,
                        null,
                        seedMoneyUnit,
                        0L)
        ));
        log.info("Member signup completed. memberId={}", member.getId());
    }

    /**
     * 이메일·비밀번호를 확인하고 JWT를 발급한다.
     * <p>
     * 모든 역할에 Access Token을 주고, Refresh Token은 {@code USER}에게만 준다({@code ADMIN}·{@code BOT}은 {@code null}이라 응답에서 빠진다).
     * 이메일이 없을 때와 비밀번호가 틀릴 때 같은 {@code LOGIN_FAILED}를 돌려 가입된 이메일인지 알 수 없게 한다.
     *
     * @param request 이메일·비밀번호
     * @return Access Token과 일반 회원에게만 발급되는 Refresh Token
     */
    @Transactional(readOnly = true)
    public TokenResponse login(LoginRequest request) {
        // 이메일 존재 여부와 비밀번호 불일치를 같은 오류로 응답해 계정 탐색을 막는다.
        Member member = memberRepository.findByEmail(request.email())
                .orElseThrow(() -> new BusinessException(ErrorCode.LOGIN_FAILED));
        if (!passwordEncoder.matches(request.password(), member.getPasswordHash())) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }

        // 모든 로그인에는 Access Token을 발급하고, 일반 회원에게만 Refresh Token을 발급한다.
        String role = member.getRole().name();
        String accessToken = jwtTokenProvider.createAccessToken(member.getId(), role);
        String refreshToken = member.getRole() == Role.USER
                ? jwtTokenProvider.createRefreshToken(member.getId(), role)
                : null;
        log.info("Member login completed. memberId={}, role={}", member.getId(), role);
        return new TokenResponse(accessToken, refreshToken);
    }

    /**
     * 일반 회원의 유효한 Refresh Token으로 새 Access Token을 발급한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>서명·만료와 토큰 종류가 Refresh인지 검사한다
     *   <li>토큰의 회원이 DB에 아직 있고, 지금도 {@code USER}이며, 토큰에 적힌 역할과 같은지 확인한다
     *   <li>Access Token만 새로 발급하고, 받은 Refresh Token은 만료 시각 그대로 돌려준다
     * </ol>
     * DB 세션이 없어 Refresh Token을 교체하거나 폐기하지 않는다. 어느 단계든 실패하면 {@code INVALID_REFRESH_TOKEN}.
     *
     * @param request 로그인 때 발급받은 Refresh Token
     * @return 새 Access Token과 계속 사용할 기존 Refresh Token
     */
    @Transactional(readOnly = true)
    public TokenResponse refresh(RefreshTokenRequest request) {
        String refreshToken = request.refreshToken();
        if (!jwtTokenProvider.validateRefreshToken(refreshToken)) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        // Refresh Token의 회원이 여전히 존재하는 일반 회원인지 확인한다.
        long memberId = jwtTokenProvider.getMemberId(refreshToken);
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));
        if (member.getRole() != Role.USER
                || !member.getRole().name().equals(jwtTokenProvider.getRole(refreshToken))) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        // 기존 Refresh Token의 만료 시각은 유지하고 Access Token만 새로 발급한다.
        String accessToken = jwtTokenProvider.createAccessToken(
                member.getId(), member.getRole().name());
        log.debug("Access token refreshed. memberId={}", member.getId());
        return new TokenResponse(accessToken, refreshToken);
    }

    /**
     * 인증된 회원의 계정 정보를 조회한다.
     *
     * @param memberId 인증된 회원 ID
     * @return 이메일·닉네임·역할·프로필 이미지·가입 시각
     */
    @Transactional(readOnly = true)
    public AuthResponse.MyInfo getMyInfo(long memberId) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        return new AuthResponse.MyInfo(
                member.getId(),
                member.getEmail(),
                member.getNickname(),
                member.getRole().name(),
                member.getProfileImgURL(),
                member.getCreatedAt());
    }

    /** 회원가입·프로필 입력 전에 닉네임을 사용할 수 있는지 조회한다. */
    @Transactional(readOnly = true)
    public AuthResponse.NicknameAvailability isNicknameAvailable(String nickname) {
        return new AuthResponse.NicknameAvailability(
                !memberRepository.existsByNickname(nickname));
    }

    /**
     * 현재 비밀번호를 확인한 뒤 새 BCrypt 해시로 교체한다.
     * <p>
     * 현재 비밀번호가 틀리면 로그인 실패와 같은 {@code LOGIN_FAILED}를 던진다.
     * 엔티티 값만 바꾸면 트랜잭션 커밋 때 JPA가 UPDATE한다.
     *
     * @param memberId 인증된 회원 ID
     * @param request 현재 비밀번호와 새 비밀번호
     */
    @Transactional
    public void changePassword(long memberId, PasswordChangeRequest request) {
        Member member = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        // 현재 비밀번호가 맞을 때만 새 비밀번호를 인코딩해 반영한다.
        if (!passwordEncoder.matches(request.currentPassword(), member.getPasswordHash())) {
            throw new BusinessException(ErrorCode.LOGIN_FAILED);
        }
        member.changePasswordHash(passwordEncoder.encode(request.newPassword()));
        log.info("Member password changed. memberId={}", memberId);
    }

    /**
     * 테스트 보조용 가입 — 회원과 기본 관심 폴더만 저장한다.
     * <p>
     * {@link #signup}과 달리 비밀번호를 해시하지 않고, 지갑·시드머니·거래 기록도 만들지 않는다.
     * <b>호출하는 곳</b> — 테스트({@code AuthServiceWatchlistFolderTest}). 운영 코드에서는 부르지 않는다.
     */
    @Transactional
    public void testSignUp(SignupRequest request) {
        Member member = new Member(request.email(), request.password(), request.nickname(),
                Role.USER, clock.instant());
        memberRepository.save(member);
        watchlistFolderRepository.save(WatchlistFolder.builder()
                .member(member)
                .name(DEFAULT_WATCHLIST_FOLDER_NAME)
                .sortOrder(0)
                .build());
    }

    /** 이메일로 회원을 찾는 보조 메서드. 없으면 {@code NoSuchElementException}이 난다. 운영 코드에서는 부르지 않는다. */
    public Member findByEmail(@Email String email) {
        return memberRepository.findByEmail(email).get();
    }
}
