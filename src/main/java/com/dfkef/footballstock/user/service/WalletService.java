package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.repository.MemberDailyAssetSnapshotRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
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
public class WalletService {

    private final WalletRepository walletRepository;
    private final MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository;
    private final Clock clock;

    @Autowired
    public WalletService(
            WalletRepository walletRepository,
            MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository,
            Clock clock
    ) {
        this.walletRepository = walletRepository;
        this.memberDailyAssetSnapshotRepository = memberDailyAssetSnapshotRepository;
        this.clock = clock;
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
        // 오늘 날짜 행은 다음 UTC 00:00 마감 때 생기므로 조회 끝은 어제다.
        LocalDate lastSnapshotDate = today.minusDays(1);

        // WEEK_1·MONTH_1은 [시작일, 어제] 구간, ALL은 오늘 이전 전부.
        List<MemberDailyAssetSnapshot> snapshotList = switch (range) {
            case WEEK_1 ->
                    memberDailyAssetSnapshotRepository
                            .findByMemberIdAndSnapshotDateBetweenOrderBySnapshotDateAsc(
                                    memberId,
                                    today.minusWeeks(1),
                                    lastSnapshotDate);
            case MONTH_1 ->
                    memberDailyAssetSnapshotRepository
                            .findByMemberIdAndSnapshotDateBetweenOrderBySnapshotDateAsc(
                                    memberId,
                                    today.minusMonths(1),
                                    lastSnapshotDate);
            case ALL ->
                    memberDailyAssetSnapshotRepository
                            .findByMemberIdAndSnapshotDateLessThanOrderBySnapshotDateAsc(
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
     * TODO 6단계: ①role 검사(BOT이면 거부) → ②자격 검사 후 미충족 시
     * {@code BONUS_NOT_ELIGIBLE} 예외 → ③충족 시
     * {@code AccountTransactionService.record(reason=DAILY_BONUS)} 호출.
     * <p>
     * <b>호출하는 곳</b> — {@code WalletController.claimDailyBonus}({@code POST /api/wallet/bonus}).
     *
     * @param memberId 보너스를 요청한 회원 ID
     */
    public void claimDailyBonus(long memberId) {
        throw new UnsupportedOperationException("TODO 6단계");
    }
}
