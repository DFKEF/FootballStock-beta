package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.market.domain.MemberDailyAssetSnapshot;
import com.dfkef.footballstock.market.dto.LeaderboardResponse;
import com.dfkef.footballstock.market.repository.MemberDailyAssetSnapshotRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 전날 UTC 마감 총자산과 현재 총자산으로 일일 수익률 순위를 계산한다 (D18). */
@Service
@RequiredArgsConstructor
public class LeaderboardService {

    private static final long BP_DENOMINATOR = 10_000L;
    private static final String MARKET_MAKER_STRATEGY = "MM";
    private static final Set<TransactionReason> EXTERNAL_PAYMENT_REASON_SET = Set.of(
            TransactionReason.SEED,
            TransactionReason.DAILY_BONUS
    );
    private static final Set<TransactionReason> DIVIDEND_REASON_SET = Set.of(
            TransactionReason.DIVIDEND
    );

    private final MemberDailyAssetSnapshotRepository memberDailyAssetSnapshotRepository;
    private final MemberRepository memberRepository;
    private final BotConfigRepository botConfigRepository;
    private final AccountTransactionRepository accountTransactionRepository;
    private final PortfolioValuationService portfolioValuationService;
    private final Clock clock;

    /**
     * 전날 UTC 마감 총자산이 있는 유저와 방향성 봇의 오늘 수익률 순위를 조회한다.
     * 오늘 받은 {@code SEED}·{@code DAILY_BONUS}는 투자 성과가 아니므로 현재
     * 총자산에서 빼고, 오늘 지급된 배당은 별도 합계로 함께 반환한다.
     * 시장조성 봇은 스냅샷을 보존한 채 조회 결과에서만 제외한다.
     *
     * @return 일일 수익률 내림차순 리더보드
     */
    @Transactional(readOnly = true)
    public List<LeaderboardResponse> getLeaderboard() {
        return getLeaderboard(LeaderboardMetric.RETURN, true);
    }

    /**
     * 요청한 지표로 전체 순위를 계산한다. 시장조성 봇과 관리자는 항상 제외한다.
     *
     * @param metric 수익률·배당 정렬 기준
     * @param includeBots 방향성 봇 포함 여부
     * @return 선택한 지표의 내림차순 리더보드
     */
    @Transactional(readOnly = true)
    public List<LeaderboardResponse> getLeaderboard(
            LeaderboardMetric metric,
            boolean includeBots
    ) {
        Instant now = clock.instant();
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        LocalDate previousDate = today.minusDays(1);

        // 전날 마감 값이 없는 회원은 오늘 수익률의 기준값이 없으므로 제외한다.
        List<MemberDailyAssetSnapshot> snapshotList =
                memberDailyAssetSnapshotRepository
                        .findBySnapshotDateOrderByMemberIdAsc(previousDate);
        if (snapshotList.isEmpty()) {
            return List.of();
        }

        // 응답 정보와 시장조성 봇 여부, 오늘 외부 순지급액·배당을 일괄 조회한다.
        List<Long> memberIdList = snapshotList.stream()
                .map(MemberDailyAssetSnapshot::getMemberId)
                .toList();
        Map<Long, Member> memberMap = memberRepository.findAllById(memberIdList).stream()
                .collect(Collectors.toMap(Member::getId, Function.identity()));
        Set<Long> marketMakerIdSet = botConfigRepository.findAllById(memberIdList).stream()
                .filter(botConfig -> MARKET_MAKER_STRATEGY.equals(botConfig.getStrategy()))
                .map(BotConfig::getBotId)
                .collect(Collectors.toSet());
        Instant todayStart = today.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant tomorrowStart = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Map<Long, Long> externalPaymentUnitMap = accountTransactionRepository
                .findMemberCashDeltaByReasonInAndCreatedAtBetween(
                        memberIdList,
                        EXTERNAL_PAYMENT_REASON_SET,
                        todayStart,
                        tomorrowStart)
                .stream()
                .collect(Collectors.toMap(
                        AccountTransactionRepository.MemberCashDelta::getMemberId,
                        AccountTransactionRepository.MemberCashDelta::getCashDeltaUnit));
        Map<Long, Long> dailyDividendUnitMap = accountTransactionRepository
                .findMemberCashDeltaByReasonInAndCreatedAtBetween(
                        memberIdList,
                        DIVIDEND_REASON_SET,
                        todayStart,
                        tomorrowStart)
                .stream()
                .collect(Collectors.toMap(
                        AccountTransactionRepository.MemberCashDelta::getMemberId,
                        AccountTransactionRepository.MemberCashDelta::getCashDeltaUnit));

        // 총자산 평가는 회원마다 DB 조회가 필요하므로 현재 트랜잭션에서 순차 계산한다.
        List<LeaderboardEntry> entryList = snapshotList.stream()
                .filter(snapshot -> memberMap.containsKey(snapshot.getMemberId()))
                .filter(snapshot -> !marketMakerIdSet.contains(snapshot.getMemberId()))
                .filter(snapshot -> memberMap.get(snapshot.getMemberId()).getRole() != Role.ADMIN)
                .filter(snapshot -> includeBots
                        || memberMap.get(snapshot.getMemberId()).getRole() != Role.BOT)
                .map(snapshot -> createEntry(
                        snapshot,
                        memberMap.get(snapshot.getMemberId()),
                        externalPaymentUnitMap.getOrDefault(snapshot.getMemberId(), 0L),
                        dailyDividendUnitMap.getOrDefault(snapshot.getMemberId(), 0L)))
                .sorted(Comparator.comparingLong(
                                (LeaderboardEntry entry) -> rankingValue(entry, metric))
                        .reversed()
                        .thenComparingLong(LeaderboardEntry::memberId))
                .toList();

        // 정렬된 위치를 1부터 시작하는 표시 순위로 변환한다.
        return IntStream.range(0, entryList.size())
                .mapToObj(index -> entryList.get(index).toResponse(index + 1))
                .toList();
    }

    /**
     * 전체 순위와 같은 기준에서 인증 회원의 행만 반환한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param metric 수익률·배당 정렬 기준
     * @param includeBots 방향성 봇 포함 여부
     * @return 인증 회원의 순위와 지표
     */
    @Transactional(readOnly = true)
    public LeaderboardResponse getMyRanking(
            long memberId,
            LeaderboardMetric metric,
            boolean includeBots
    ) {
        return getLeaderboard(metric, includeBots).stream()
                .filter(response -> response.memberId() == memberId)
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.LEADERBOARD_ENTRY_NOT_FOUND));
    }

    private long rankingValue(LeaderboardEntry entry, LeaderboardMetric metric) {
        return switch (metric) {
            case RETURN -> entry.dailyReturnBp();
            case DIVIDEND -> entry.dailyDividendUnit();
        };
    }

    private LeaderboardEntry createEntry(
            MemberDailyAssetSnapshot snapshot,
            Member member,
            long externalPaymentUnit,
            long dailyDividendUnit
    ) {
        long previousTotalAssetUnit = snapshot.getTotalAsset();
        if (previousTotalAssetUnit <= 0) {
            throw new IllegalStateException(
                    "previous total asset must be positive. memberId=" + member.getId());
        }

        long totalAssetUnit = portfolioValuationService.totalAssetUnit(member.getId());
        long adjustedTotalAssetUnit = Math.subtractExact(totalAssetUnit, externalPaymentUnit);
        long assetChangeUnit = Math.subtractExact(adjustedTotalAssetUnit, previousTotalAssetUnit);
        long dailyReturnBp = Math.floorDiv(
                Math.multiplyExact(assetChangeUnit, BP_DENOMINATOR),
                previousTotalAssetUnit);

        return new LeaderboardEntry(
                member.getId(),
                member.getNickname(),
                member.getRole().name(),
                totalAssetUnit,
                dailyReturnBp,
                dailyDividendUnit
        );
    }

    private record LeaderboardEntry(
            long memberId,
            String nickname,
            String role,
            long totalAssetUnit,
            long dailyReturnBp,
            long dailyDividendUnit
    ) {

        private LeaderboardResponse toResponse(int rank) {
            return new LeaderboardResponse(
                    rank,
                    memberId,
                    nickname,
                    role,
                    totalAssetUnit,
                    dailyReturnBp,
                    dailyDividendUnit
            );
        }
    }

    /** 리더보드의 정렬 기준. */
    public enum LeaderboardMetric {
        RETURN,
        DIVIDEND
    }
}
