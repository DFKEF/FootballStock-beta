package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.bot.domain.BotStrategyType;
import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.repository.MemberDailyAssetSnapshotRepository;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 회원별 예약 포함 총자산과 순위 지표를 평가하고 UTC 하루 마감 값을 보존한다.
 * <p>
 * <b>왜 있나</b> — 리더보드 일일 수익률의 기준값(전날 마감 총자산)과 자산 추이 화면의 재료를 남기기 위해서다(D18).
 * <b>읽는 곳</b> — {@code LeaderboardService}, {@code WalletService}.
 * 오늘 행은 기동 시와 매시 정각에 갱신하며, 과거 마감 행은 다시 평가하지 않는다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DailyAssetSnapshotService {

    private static final long BP_DENOMINATOR = 10_000L;
    private static final Set<TransactionReason> EXTERNAL_PAYMENT_REASON_SET = Set.of(
            TransactionReason.SEED, TransactionReason.DAILY_BONUS);
    private static final Set<TransactionReason> DIVIDEND_REASON_SET = Set.of(TransactionReason.DIVIDEND);

    private final MemberRepository memberRepository;
    private final PortfolioValuationService portfolioValuationService;
    private final MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository;
    private final BotConfigRepository botConfigRepository;
    private final AccountTransactionRepository accountTransactionRepository;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    // ponytail: 단일 서버의 평가·마감을 직렬화한다. 다중 서버 운영 시 DB 기반 배치 잠금으로 교체한다.
    private final ReentrantLock evaluationLock = new ReentrantLock();

    /**
     * 기동 시 한 번, 이후 UTC 01~23시 정각에 오늘 행의 총자산·수익률·배당을 함께 갱신한다.
     * 0시의 오늘 평가는 snapshotPreviousDay가 전날 마감을 커밋한 뒤 수행한다.
     * 외부 트랜잭션은 잠금 전에 분리하고 실제 평가 트랜잭션의 커밋까지 잠금을 유지한다.
     *
     * <p><b>왜 미리 평가하나</b>: 순위 요청마다 회원 전체 자산을 다시 계산하지 않도록,
     * {@code LeaderboardService}는 여기서 저장한 오늘 행만 읽는다. 순위는 마지막 정각 평가 기준이다.
     */
    @Scheduled(cron = "0 0 1-23 * * *", zone = "UTC")
    @Scheduled(initialDelay = 0)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void refreshToday() {
        evaluationLock.lock();
        try {
            evaluateDate(false);
        } finally {
            evaluationLock.unlock();
        }
    }

    /**
     * 직전 UTC 날짜의 최종 총자산을 다시 평가한 뒤 마감하고 오늘 평가 행을 준비한다.
     * 사람과 봇을 모두 적재하며, 이미 마감한 회원의 값과 시각은 갱신하지 않는다.
     * 자정 스케줄만 마감을 수행한다. 기동 시 누락된 과거 날짜를 현재 자산으로 채우지 않는다.
     */
    @Scheduled(cron = "0 0 0 * * *", zone = "UTC")
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void snapshotPreviousDay() {
        evaluationLock.lock();
        try {
            evaluateDate(true);
            evaluateDate(false);
        } finally {
            evaluationLock.unlock();
        }
    }

    /*
        PRIVATE
     */

    /**
     * 같은 읽기 시점에서 한 날짜를 평가하고 커밋한다. 날짜가 바뀌면 전체 롤백 후 새 날짜로 다시 평가한다.
     * 호출: refreshToday, snapshotPreviousDay. 이 메서드가 반환할 때 커밋·롤백도 끝나 있다.
     *
     * <p><b>예시</b>: 23:59:59에 오늘 평가를 시작해 00:00:01에 끝나면, 이 묶음은 롤백하고
     * 새 날짜 기준으로 한 번 더 평가한다. 어제 행에 오늘 시각의 자산이 섞이지 않게 하려는 것이다.
     */
    private void evaluateDate(boolean closePreviousDay) {
        // 매번 새 트랜잭션에서, 평가 도중 다른 커밋이 끼어들어도 같은 시점의 값을 읽도록 한다.
        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transactionTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);

        boolean completed = false;
        while (!completed) {
            completed = Boolean.TRUE.equals(transactionTemplate.execute(status -> {
                // 잠금을 획득한 뒤 한 번 정한 UTC 날짜와 시각을 모든 회원에게 사용한다.
                Instant now = clock.instant();
                LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
                LocalDate snapshotDate = closePreviousDay ? today.minusDays(1) : today;
                saveEvaluation(snapshotDate, now, closePreviousDay);

                // 자정을 넘긴 평가 묶음은 공개하지 않고 새 UTC 날짜에서 다시 준비한다.
                if (!today.equals(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC))) {
                    log.warn("Daily asset evaluation crossed UTC midnight and will be retried. snapshotDate={}, closed={}",
                            snapshotDate, closePreviousDay);
                    status.setRollbackOnly();
                    return false;
                }
                return true;
            }));
        }
    }

    /**
     * 회원·자산·오늘 지급액을 일괄 읽어 날짜별 평가 행에 반영한다.
     * ORM 조회와 관리 엔티티 변경은 같은 트랜잭션 스레드에서 순차 처리한다.
     * 호출: evaluateDate의 REPEATABLE_READ 트랜잭션.
     *
     * <p><b>예시</b>: 전날 마감 1,000,000, 오늘 총자산 1,060,000, 오늘 받은 보너스 10,000이면
     * 수익률은 (1,060,000 − 10,000 − 1,000,000) × 10,000 ÷ 1,000,000 = 500bp(5%)다.
     */
    private void saveEvaluation(LocalDate snapshotDate, Instant now, boolean closePreviousDay) {
        /*
            1단계: 대상 회원과 날짜별 행, 전날 마감 기준을 한 번씩 읽는다.
                  마감 대상 날짜 이후 가입한 회원의 자산을 과거 행으로 만들지 않는다
         */
        Instant fromInclusive = snapshotDate.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toExclusive = snapshotDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        List<Member> memberList = memberRepository.findAll().stream()
                .filter(member -> !closePreviousDay || member.getCreatedAt().isBefore(toExclusive))
                .toList();
        Map<Long, MemberDailyAssetSnapshot> snapshotMap = memberDailyAssetSnapshotRepository
                .findBySnapshotDateOrderByMemberIdAsc(snapshotDate).stream()
                .collect(Collectors.toMap(MemberDailyAssetSnapshot::getMemberId, Function.identity()));
        Map<Long, MemberDailyAssetSnapshot> previousSnapshotMap = memberDailyAssetSnapshotRepository
                .findBySnapshotDateOrderByMemberIdAsc(snapshotDate.minusDays(1)).stream()
                .filter(snapshot -> snapshot.getClosedAt() != null)
                .collect(Collectors.toMap(MemberDailyAssetSnapshot::getMemberId, Function.identity()));
        List<Long> memberIdList = memberList.stream()
                .filter(member -> !snapshotMap.containsKey(member.getId())
                        || snapshotMap.get(member.getId()).getClosedAt() == null)
                .map(Member::getId)
                .toList();
        if (memberIdList.isEmpty()) {
            log.debug("Daily asset evaluation skipped: no open snapshot. snapshotDate={}, closed={}",
                    snapshotDate, closePreviousDay);
            return;
        }

        /*
            2단계: 예약 자산까지 일괄 평가하고 같은 UTC 구간의 외부 지급·배당을 집계한다.
                  순위 조회에서는 이 저장소와 평가 서비스를 다시 호출하지 않는다
         */
        Map<Long, Long> totalAssetMap = portfolioValuationService.totalAssetUnits(memberIdList);
        Set<Long> marketMakerIdSet = botConfigRepository.findAllById(memberIdList).stream()
                .filter(botConfig -> botConfig.getStrategy() == BotStrategyType.MM)
                .map(BotConfig::getBotId)
                .collect(Collectors.toSet());
        // 시드·보너스는 투자 성과가 아니라 수익률에서 뺀다. 배당은 따로 순위 값으로 쓴다.
        Map<Long, Long> externalPaymentUnitMap = cashDeltaMap(
                memberIdList, EXTERNAL_PAYMENT_REASON_SET, fromInclusive, toExclusive);
        Map<Long, Long> dailyDividendUnitMap = cashDeltaMap(
                memberIdList, DIVIDEND_REASON_SET, fromInclusive, toExclusive);

        /*
            3단계: 마감 기준이 있는 일반 회원·방향성 봇만 순위에 참여시킨다.
                  전날 기준이 없으면 수익률을 만들지 않으며 MM·관리자도 자산 이력은 보존한다
         */
        List<MemberDailyAssetSnapshot> snapshotList = new ArrayList<>();
        for (Member member : memberList) {
            // 이미 마감한 행은 건드리지 않고, 오늘 처음 평가하는 회원은 새 행을 만든다.
            MemberDailyAssetSnapshot snapshot = snapshotMap.get(member.getId());
            if (snapshot != null && snapshot.getClosedAt() != null) {
                continue;
            }
            long totalAssetUnit = totalAssetMap.get(member.getId());
            if (snapshot == null) {
                snapshot = MemberDailyAssetSnapshot.create(
                        member.getId(), member.getRole(), snapshotDate, totalAssetUnit);
            }

            // 전날 마감이 있는 일반 회원·방향성 봇만 수익률을 계산한다.
            MemberDailyAssetSnapshot previousSnapshot = previousSnapshotMap.get(member.getId());
            boolean leaderboardEligible = previousSnapshot != null
                    && (member.getRole() == Role.USER || member.getRole() == Role.BOT)
                    && !marketMakerIdSet.contains(member.getId());
            Long dailyReturnBp = leaderboardEligible
                    ? calculateDailyReturnBp(
                            member.getId(),
                            totalAssetUnit,
                            externalPaymentUnitMap.getOrDefault(member.getId(), 0L),
                            previousSnapshot.getTotalAsset())
                    : null;

            // 총자산·순위 지표를 같은 평가 시각으로 반영하고, 자정 실행이면 마감한다.
            snapshot.updateEvaluation(
                    totalAssetUnit,
                    leaderboardEligible,
                    dailyReturnBp,
                    dailyDividendUnitMap.getOrDefault(member.getId(), 0L),
                    now);
            if (closePreviousDay) {
                snapshot.close(now);
            }
            snapshotList.add(snapshot);
        }

        // 함께 성공하거나 실패하도록 한 트랜잭션에서 저장한다. 마감 이후 오늘 준비는 별도 트랜잭션이다.
        memberDailyAssetSnapshotRepository.saveAll(snapshotList);
        log.info("Daily asset snapshots evaluated. snapshotDate={}, snapshotCount={}, closed={}",
                snapshotDate, snapshotList.size(), closePreviousDay);
    }

    /** 외부 지급과 배당 집계가 공유하는 회원별 합계 변환. 기록이 없는 회원은 호출부에서 0을 사용한다. */
    private Map<Long, Long> cashDeltaMap(List<Long> memberIdList, Set<TransactionReason> reasonSet,
                                       Instant fromInclusive, Instant toExclusive) {
        return accountTransactionRepository.findMemberCashDeltaByReasonInAndCreatedAtBetween(
                        memberIdList, reasonSet, fromInclusive, toExclusive).stream()
                .collect(Collectors.toMap(
                        AccountTransactionRepository.MemberCashDelta::getMemberId,
                        AccountTransactionRepository.MemberCashDelta::getCashDeltaUnit));
    }

    /** 외부 지급액을 제외한 자산 변화율(bp)을 정수 내림으로 계산한다. 호출: saveEvaluation. */
    private long calculateDailyReturnBp(long memberId, long totalAssetUnit,
                                        long externalPaymentUnit, long previousTotalAssetUnit) {
        if (previousTotalAssetUnit <= 0) {
            throw new IllegalStateException("previous total asset must be positive. memberId=" + memberId);
        }
        long adjustedTotalAssetUnit = Math.subtractExact(totalAssetUnit, externalPaymentUnit);
        long assetChangeUnit = Math.subtractExact(adjustedTotalAssetUnit, previousTotalAssetUnit);
        return Math.floorDiv(Math.multiplyExact(assetChangeUnit, BP_DENOMINATOR), previousTotalAssetUnit);
    }
}
