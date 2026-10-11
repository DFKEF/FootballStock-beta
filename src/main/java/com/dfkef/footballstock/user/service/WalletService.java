package com.dfkef.footballstock.user.service;

import lombok.extern.slf4j.Slf4j;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.service.PortfolioValuationService;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.repository.MemberDailyAssetSnapshotRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 지갑 잔액 조회, 하루 마감 총자산 추이 조회, 저자산 충전 보너스를 담당한다.
 * <p>
 * <b>호출하는 곳</b> — {@code WalletController}.
 * 추이는 {@code DailyAssetSnapshotService}가 매일 UTC 00:00에 쌓은 {@code MemberDailyAssetSnapshot}을 읽기만 한다.
 */
@Service
@Slf4j
public class WalletService {

    private final WalletRepository walletRepository;
    private final MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository;
    private final Clock clock;
    private final MemberRepository memberRepository;
    private final PortfolioValuationService portfolioValuationService;
    private final MarketConfigService marketConfigService;
    private final AccountTransactionRepository accountTransactionRepository;
    private final AccountTransactionService accountTransactionService;

    @Autowired
    public WalletService(
            WalletRepository walletRepository,
            MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository,
            Clock clock,
            MemberRepository memberRepository,
            PortfolioValuationService portfolioValuationService,
            MarketConfigService marketConfigService,
            AccountTransactionRepository accountTransactionRepository,
            AccountTransactionService accountTransactionService
    ) {
        this.walletRepository = walletRepository;
        this.memberDailyAssetSnapshotRepository = memberDailyAssetSnapshotRepository;
        this.clock = clock;
        this.memberRepository = memberRepository;
        this.portfolioValuationService = portfolioValuationService;
        this.marketConfigService = marketConfigService;
        this.accountTransactionRepository = accountTransactionRepository;
        this.accountTransactionService = accountTransactionService;
    }

    /** 기존 자산 추이 조회 테스트용 구성. 보너스에 필요한 의존성은 {@code null}이라 이 생성자로는 보너스를 지급할 수 없다. */
    WalletService(WalletRepository walletRepository,
                  MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository, Clock clock) {
        this(walletRepository, memberDailyAssetSnapshotRepository, clock, null, null, null, null, null);
    }

    /** 자산 추이 저장소 없이 만드는 생성자(같은 패키지의 테스트용). Spring은 위의 {@code @Autowired} 생성자를 쓴다. */
    WalletService(WalletRepository walletRepository, Clock clock) {
        this(walletRepository, null, clock);
    }

    /**
     * 내 지갑 잔액을 조회한다.
     * <p>
     * 저장 단위인 unit을 표시 단위인 pt로 내림 변환한다. 조회 경로이므로 지갑 행에
     * 비관적 락을 걸지 않는다.
     *
     * @param memberId 조회할 회원 ID
     * @return 잔액·예약액(pt)
     */
    @Transactional(readOnly = true)
    public WalletResponse getWallet(long memberId) {
        Wallet wallet = walletRepository.findById(memberId)
                .orElseThrow(() -> new IllegalStateException(
                        "wallet not found. memberId=" + memberId));

        return new WalletResponse(
                Money.unitToPtFloor(wallet.getBalance()),
                Money.unitToPtFloor(wallet.getLockedBalance())
        );
    }

    /**
     * 예약 현금과 예약 주식을 포함한 일별 총자산 추이를 조회한다.
     * 조회 종료점은 오늘 UTC 자정 전까지 마감된 스냅샷이다.
     *
     * @param memberId 조회할 회원 ID
     * @param range 1주·1개월·전체 조회 범위
     * @return 날짜 오름차순 총자산 추이
     */
    @Transactional(readOnly = true)
    public List<WalletResponse.AssetHistoryPoint> getAssetHistory(
            long memberId,
            WalletResponse.AssetHistoryRange range
    ) {
        // 스냅샷 날짜가 UTC 기준이므로 오늘도 UTC 날짜로 구한다.
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        // 오늘의 평가 행은 자산 추이가 아니므로 어제까지 마감된 행만 읽는다.
        LocalDate lastSnapshotDate = today.minusDays(1);

        // WEEK_1·MONTH_1은 [시작일, 어제] 구간, ALL은 오늘 이전 전부.
        List<MemberDailyAssetSnapshot> snapshotList = switch (range) {
            case WEEK_1 ->
                    memberDailyAssetSnapshotRepository
                            .findByMemberIdAndClosedAtIsNotNullAndSnapshotDateBetweenOrderBySnapshotDateAsc(
                                    memberId,
                                    today.minusWeeks(1),
                                    lastSnapshotDate);
            case MONTH_1 ->
                    memberDailyAssetSnapshotRepository
                            .findByMemberIdAndClosedAtIsNotNullAndSnapshotDateBetweenOrderBySnapshotDateAsc(
                                    memberId,
                                    today.minusMonths(1),
                                    lastSnapshotDate);
            case ALL ->
                    memberDailyAssetSnapshotRepository
                            .findByMemberIdAndClosedAtIsNotNullAndSnapshotDateLessThanOrderBySnapshotDateAsc(
                                    memberId,
                                    today);
        };

        // JPA 관리 엔티티는 현재 트랜잭션 스레드에서 조회 응답으로 변환한다.
        return snapshotList.stream()
                .map(snapshot -> new WalletResponse.AssetHistoryPoint(
                        snapshot.getSnapshotDate(),
                        snapshot.getTotalAsset()))
                .toList();
    }

    /**
     * 저자산 충전 보너스를 지급한다 (D15/D25).
     * <p>
     * 총자산이 {@code 20,000pt} 미만인 회원이 하루 한 번 요청 시 {@code 20,000pt}까지
     * 충전한다. <b>총자산 = (balance + lockedBalance) + Σ(quantity + lockedQuantity) ×
     * 시가</b> — 예약분을 반드시 포함한다. 가용 잔액만 세면 "전 재산을 매수 주문에
     * 예약해 가난해 보이게 만들고 → 보너스 수령 → 주문 취소로 복구"하는 악용이
     * 가능하다. 시가평가에는 최근 체결가가 필요해 market 조회에 의존하고,
     * 마지막 수령일 검사에는 주입된 {@link Clock}을 사용한다.
     * <p>
     * <b>{@code role=BOT} 회원은 자격 검사 이전에 거부한다 (D42).</b> 보너스의 목적은
     * 사람이 파산해 이탈하는 것을 막는 것인데 봇은 이탈하지 않는다. 봇에게 리필하면
     * 잘못된 전략의 봇도 자본이 줄지 않아, 유저가 늘어도 시장 지분이 봇에 고정된다.
     * 봇 손실은 실제로 자본을 줄여야 D18 리더보드가 밸런싱 계기판으로 쓸모가 있다.
     * <p>
     * 지갑 락 아래 역할·UTC 수령일·예약분을 포함한 총자산을 확인한다.
     * 부족분 입금과 {@code DAILY_BONUS} 거래 기록은 같은 트랜잭션에서 반영한다.
     * <p><b>흐름</b>
     * <ol>
     *   <li>지갑·회원 락을 잡고, 일반 회원이 아니거나 탈퇴했으면 거절한다.</li>
     *   <li>오늘(UTC) 이미 받았으면 거절한다.</li>
     *   <li>예약분까지 포함한 총자산이 기준선 이상이면 거절하고, 아니면 부족분을 계산한다.</li>
     *   <li>부족분을 입금하고 보너스 계좌 → 회원 거래 기록을 남긴다.</li>
     * </ol>
     * <p>
     * <b>호출하는 곳</b> — {@code WalletController.claimDailyBonus}({@code POST /api/wallet/bonus}).
     *
     * @param memberId 보너스를 요청한 회원 ID
     */
    @Transactional
    public void claimDailyBonus(long memberId) {
        /*
            1단계: 같은 회원의 중복 수령과 탈퇴가 지급 사이에 끼어들지 않도록 잠근다.
                  일반 회원이 아니거나 이미 탈퇴했으면 받을 수 없다
         */
        Wallet wallet = walletRepository.findWithLockByMemberId(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        Member member = memberRepository.findWithLockById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.getRole() != Role.USER || memberRepository.isWithdrawnWithLock(memberId)) {
            throw new BusinessException(ErrorCode.BONUS_NOT_ELIGIBLE);
        }

        /*
            2단계: UTC 하루 구간으로 지급 기록을 확인한다. 지갑 락이 같은 회원의 요청을 직렬화한다
         */
        LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
        Instant fromInclusive = today.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toExclusive = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        if (accountTransactionRepository
                .existsByMemberIdAndReasonAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                        memberId, TransactionReason.DAILY_BONUS, fromInclusive, toExclusive)) {
            throw new BusinessException(ErrorCode.BONUS_NOT_ELIGIBLE);
        }

        /*
            3단계: 예약 자산까지 평가한 총자산이 기준선보다 작을 때만 부족분을 계산한다
         */
        long thresholdUnit = Money.ptToUnit(marketConfigService.getDailyBonusThresholdPt());
        long totalAssetUnit = portfolioValuationService.totalAssetUnit(memberId);
        if (totalAssetUnit >= thresholdUnit) {
            throw new BusinessException(ErrorCode.BONUS_NOT_ELIGIBLE);
        }

        long bonusUnit = Math.subtractExact(thresholdUnit, totalAssetUnit);

        /*
            4단계: 지갑 입금과 발행처의 반대 기록을 함께 저장한다
         */
        wallet.deposit(bonusUnit);
        accountTransactionService.record(null, List.of(
                new EntryLine(TransactionReason.DAILY_BONUS, AccountType.BONUS_POOL,
                        null, null, -bonusUnit, 0L),
                new EntryLine(TransactionReason.DAILY_BONUS, AccountType.USER,
                        member, null, bonusUnit, 0L)));

        log.info("Daily bonus paid. memberId={}, bonusUnit={}, totalAssetUnit={}", memberId, bonusUnit, totalAssetUnit);
    }
}
