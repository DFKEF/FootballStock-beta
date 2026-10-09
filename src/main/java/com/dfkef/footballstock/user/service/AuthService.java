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
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.MemberSettings;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.AuthResponse;
import com.dfkef.footballstock.user.dto.LoginRequest;
import com.dfkef.footballstock.user.dto.MyInfoUpdateRequest;
import com.dfkef.footballstock.user.dto.MemberSettingsRequest;
import com.dfkef.footballstock.user.dto.MemberSettingsResponse;
import com.dfkef.footballstock.user.dto.PasswordChangeRequest;
import com.dfkef.footballstock.user.dto.RefreshTokenRequest;
import com.dfkef.footballstock.user.dto.SignupRequest;
import com.dfkef.footballstock.user.dto.TokenResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.MemberSettingsRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import jakarta.validation.constraints.Email;
import java.time.Clock;
import java.time.Instant;
import java.util.TreeSet;
import java.util.Set;
import java.util.List;
import java.util.UUID;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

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
    private final MemberSettingsRepository memberSettingsRepository;
    private final HoldingRepository holdingRepository;
    private final OrderRepository orderRepository;
    private final PlayerRepository playerRepository;
    private final OrderService orderService;
    private final WatchlistFolderRepository watchlistFolderRepository;
    private final WalletRepository walletRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final AccountTransactionService accountTransactionService;
    private final Clock clock;
    private final ProfileImageService profileImageService;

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
        if (request.email().toLowerCase(Locale.ROOT).endsWith("@deleted.invalid")
                || memberRepository.existsByEmail(request.email())) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        if (request.nickname().startsWith("탈퇴_") || memberRepository.existsByNickname(request.nickname())) {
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
        if (member.getWithdrawnAt() != null
                || !passwordEncoder.matches(request.password(), member.getPasswordHash())) {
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
        if (member.getWithdrawnAt() != null || member.getRole() != Role.USER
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
                profileImageService.getImageUrl(memberId, member.getProfileImgURL()),
                member.getCreatedAt());
    }

    /**
     * 내 닉네임을 변경하고 저장된 계정 정보를 반환한다.
     * <p>자신의 현재 닉네임은 허용한다. 동시 변경의 중복은 DB UNIQUE 제약에서 확인한다.
     * <p><b>왜 두 번 확인하나</b>
     * <ul>
     *   <li>먼저 조회로 확인하면 흔한 중복은 저장 전에 바로 거절할 수 있다.</li>
     *   <li>그래도 두 요청이 동시에 같은 닉네임을 고르면 조회만으로는 막지 못한다. 그래서 즉시 저장해 UNIQUE 위반을 같은 오류로 바꾼다.</li>
     * </ul>
     * <p><b>호출하는 곳</b>: {@code AuthController.updateMyInfo}({@code POST /api/auth/my}).
     *
     * @param memberId 인증된 회원 ID
     * @param request 새 표시 이름
     * @return 변경된 내 정보
     */
    @Transactional
    public AuthResponse.MyInfo updateMyInfo(long memberId, MyInfoUpdateRequest request) {
        /*
            1단계: 현재 회원을 조회하고 다른 회원이 쓰는 닉네임인지 확인한다.
                  지금 쓰는 닉네임 그대로면 바꿀 것이 없어 바로 돌려준다
         */
        Member member = findActiveMemberWithLock(memberId);

        if (member.getNickname().equals(request.nickname())) {
            return getMyInfo(memberId);
        }
        if (request.nickname().startsWith("탈퇴_") || memberRepository.existsByNickname(request.nickname())) {
            throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
        }

        /*
            2단계: 변경을 즉시 저장해 동시 요청의 UNIQUE 위반도 같은 오류로 반환한다
         */
        member.changeNickname(request.nickname());
        try {
            memberRepository.saveAndFlush(member);
        } catch (DataIntegrityViolationException exception) {
            throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
        }

        log.info("Member nickname changed. memberId={}", memberId);
        return getMyInfo(memberId);
    }

    /**
     * 저장된 회원 설정을 반환한다. 설정이 없는 기존 회원에게는 기본값을 반환한다.
     * <p>설정 행은 처음 변경할 때 만들어진다. 그래서 한 번도 바꾸지 않은 회원은 행이 없고, 조회만으로는 행을 만들지 않는다.
     * <p><b>호출하는 곳</b>: {@code AuthController.getSettings}({@code GET /api/auth/my/settings}).
     *
     * @param memberId 인증된 회원 ID
     * @return 알림 수신 여부·화면 테마·기본 차트
     */
    @Transactional(readOnly = true)
    public MemberSettingsResponse getSettings(long memberId) {
        memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        // 저장된 설정이 없으면 저장하지 않은 기본값 객체로 응답한다.
        MemberSettings settings = memberSettingsRepository.findById(memberId)
                .orElseGet(() -> new MemberSettings(memberId));

        return toSettingsResponse(settings);
    }

    /**
     * 회원 설정의 제공된 항목만 저장한다.
     * <p>회원 행을 잠가 첫 설정 생성과 동시 변경을 직렬화한다.
     * <p><b>왜 회원 행을 잠그나</b>: 설정 행이 아직 없을 때 두 요청이 동시에 들어오면 둘 다 새 행을 만들려 한다.
     * 이미 있는 회원 행을 먼저 잠그면 두 번째 요청은 첫 요청이 끝난 뒤 저장된 행을 읽는다.
     * <p><b>호출하는 곳</b>: {@code AuthController.updateSettings}({@code PATCH /api/auth/my/settings}).
     *
     * @param memberId 인증된 회원 ID
     * @param request 부분 변경할 설정
     * @return 저장한 설정
     */
    @Transactional
    public MemberSettingsResponse updateSettings(long memberId, MemberSettingsRequest request) {
        /*
            1단계: 같은 회원의 설정 생성·변경이 겹치지 않도록 회원을 먼저 잠근다.
                  설정 행이 없으면 기본값으로 새로 만든다
         */
        findActiveMemberWithLock(memberId);
        MemberSettings settings = memberSettingsRepository.findById(memberId)
                .orElseGet(() -> new MemberSettings(memberId));

        /*
            2단계: 설정이 제공된 항목만 변경하고 한 행으로 저장한다
         */
        settings.update(request);
        memberSettingsRepository.save(settings);

        log.info("Member settings updated. memberId={}", memberId);
        return toSettingsResponse(settings);
    }

    /**
     * 주식이 없는 일반 회원의 주문·잔고·계정을 같은 트랜잭션에서 정리한다.
     * <p>예약 주식도 남은 주식으로 센다. 현금과 미지급 배당은 포기하며 FT 기록은 삭제하지 않는다.
     * 선수 → 주문 → 지갑 → 회원 순서로 잠그고, 잠금 전후 종목이 달라지면 전체를 롤백한다.
     * <p><b>왜 행을 지우지 않나</b>: 회원 행은 주문·체결·거래 기록이 참조한다. 그래서 행은 남기고
     * {@code Member.withdraw}가 탈퇴 시각을 적고 이메일·닉네임을 익명 값으로 바꾸며 비밀번호를 무효로 만든다.
     * 프로필 사진 주소는 {@code ProfileImageService.delete}가 지우고, 파일은 커밋 뒤 삭제된다.
     * 로그인·토큰 재발급·인증 필터({@code JwtAuthFilter})는 이 시각을 보고 막는다.
     * <p><b>흐름</b>
     * <ol>
     *   <li>보유·활성 주문 종목의 선수 락을 ID 순으로 잡는다.</li>
     *   <li>주식이 남아 있으면 거절하고, 없으면 종목마다 활성 주문을 취소한다.</li>
     *   <li>지갑·회원 락을 잡고 자격과 남은 주문·예약을 다시 확인한다.</li>
     *   <li>남은 현금을 소각 계좌로 옮기고 탈퇴 시각을 남긴다.</li>
     * </ol>
     * <p><b>호출하는 곳</b>: {@code AuthController.withdraw}({@code DELETE /api/auth/delete-account}).
     *
     * @param memberId 인증된 일반 회원 ID
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void withdraw(long memberId) {
        /*
            1단계: 보유 종목과 활성 주문 종목을 모아 선수 락부터 ID 순서로 잡는다
         */
        List<OrderStatus> activeStatuses = List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED);
        List<Holding> holdings = holdingRepository.findByMemberId(memberId);

        Set<Long> playerIds = new TreeSet<>(orderRepository.findActivePlayerIds(memberId, activeStatuses));
        holdings.forEach(holding -> playerIds.add(holding.getPlayerId()));

        for (Long playerId : playerIds) {
            playerRepository.findWithLockById(playerId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        }

        /*
            2단계: 주식이 남아 있으면 주문이나 현금을 바꾸기 전에 탈퇴를 거절한다.
                  주식이 없으면 종목마다 남은 활성 주문을 취소해 예약을 푼다
         */
        requireNoShares(memberId);

        for (Long playerId : playerIds) {
            orderService.cancelActiveOrders(memberId, playerId);
        }

        /*
            3단계: 새 주문·보너스·배당과 같은 지갑 락을 잡은 뒤 자격과 종목을 다시 확인한다.
                  이미 탈퇴한 회원이면 그대로 끝내고, 일반 회원이 아니면 거절한다.
                  락을 잡기 전에 새 주문이나 예약이 생겼으면 충돌로 거절해 전체를 롤백한다
         */
        Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        Member member = memberRepository.findWithLockById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        if (member.getWithdrawnAt() != null) {
            log.debug("Member already withdrawn. memberId={}", memberId);
            return;
        }
        if (member.getRole() != Role.USER) {
            throw new BusinessException(ErrorCode.ACCOUNT_WITHDRAWAL_NOT_ALLOWED);
        }

        requireNoShares(memberId);
        if (!orderRepository.findActivePlayerIds(memberId, activeStatuses).isEmpty()
                || wallet.getLockedBalance() != 0) {
            throw new BusinessException(ErrorCode.ACCOUNT_WITHDRAWAL_CONFLICT);
        }

        /*
            4단계: 잔여 현금을 별도 소각 계좌로 옮겨 거래 기록 합계를 보존하고, 탈퇴 시각을 남긴다
         */
        long remainingBalanceUnit = wallet.getBalance();
        if (remainingBalanceUnit > 0) {
            wallet.withdraw(remainingBalanceUnit);
            accountTransactionService.record(memberId, List.of(
                    new EntryLine(TransactionReason.ACCOUNT_WITHDRAWAL, AccountType.USER,
                            member, null, -remainingBalanceUnit, 0L),
                    new EntryLine(TransactionReason.ACCOUNT_WITHDRAWAL, AccountType.WITHDRAWAL_SINK,
                            null, null, remainingBalanceUnit, 0L)));
        }

        Instant now = clock.instant();
        // 같은 트랜잭션에서 주소를 지우고, 파일은 탈퇴가 커밋된 뒤 삭제한다.
        profileImageService.delete(memberId);
        anonymizeMember(member, now);
        memberRepository.saveAndFlush(member);

        log.info("Member withdrawal completed. memberId={}, forfeitedBalanceUnit={}", memberId, remainingBalanceUnit);
    }

    /** 회원 변경과 탈퇴를 직렬화하고, 탈퇴가 먼저 끝났으면 변경을 거절한다. 호출: {@link #updateMyInfo}, {@link #updateSettings}, {@link #changePassword}. */
    private Member findActiveMemberWithLock(long memberId) {
        Member member = memberRepository.findWithLockById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.getWithdrawnAt() != null) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
        return member;
    }

    /**
     * 일반 입력에서 예약된 이름을 사용하며, 기존 데이터와 충돌하는 후보는 다시 생성한다.
     * <p>탈퇴 이메일({@code @deleted.invalid})과 닉네임({@code 탈퇴_})은 가입·닉네임 변경에서 막아 둔 형식이라
     * 일반 회원과 겹치지 않는다. UUID로 만들고, 그래도 이미 있으면 다시 만든다. 호출: {@link #withdraw}.
     */
    private void anonymizeMember(Member member, Instant now) {
        String anonymousEmail;
        String anonymousNickname;
        do {
            String identifier = UUID.randomUUID().toString().replace("-", "");
            anonymousEmail = "withdrawn-" + identifier + "@deleted.invalid";
            anonymousNickname = "탈퇴_" + identifier.substring(0, 17);
        } while (memberRepository.existsByEmail(anonymousEmail)
                || memberRepository.existsByNickname(anonymousNickname));

        member.withdraw(now, anonymousEmail, anonymousNickname);
    }

    /** 매도 주문에 예약된 주식도 회원 소유이므로 탈퇴 전에 모두 팔아야 한다. 호출: {@link #withdraw}(락 전·후 두 번). */
    private void requireNoShares(long memberId) {
        if (holdingRepository.hasShares(memberId)) {
            throw new BusinessException(ErrorCode.ACCOUNT_WITHDRAWAL_NOT_ALLOWED);
        }
    }

    /** 설정 조회와 변경이 같은 응답 형태를 사용하도록 변환을 모은다. 호출: {@link #getSettings}, {@link #updateSettings}. */
    private MemberSettingsResponse toSettingsResponse(MemberSettings settings) {
        return new MemberSettingsResponse(
                settings.isTradeNotificationEnabled(),
                settings.isDividendNotificationEnabled(),
                settings.isFixtureNotificationEnabled(),
                settings.isPlayerStatusNotificationEnabled(),
                settings.getTheme(),
                settings.getDefaultChart());
    }

    /** 회원가입·프로필 입력 전에 닉네임을 사용할 수 있는지 조회한다. */
    @Transactional(readOnly = true)
    public AuthResponse.NicknameAvailability isNicknameAvailable(String nickname) {
        return new AuthResponse.NicknameAvailability(
                !nickname.startsWith("탈퇴_") && !memberRepository.existsByNickname(nickname));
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
        Member member = findActiveMemberWithLock(memberId);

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
