package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.*;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.dto.StatScoreData.Stat;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 경기 종료 시점의 보유량을 저장하고, 정정 유예가 끝나면 그 저장값을 기준으로 배당을 지급한다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DividendService {

    private final PlayerRepository playerRepository;
    private final FixtureRepository fixtureRepository;
    private final PlayerMatchStatRepository playerMatchStatRepository;
    private final HoldingRepository holdingRepository;
    private final MemberRepository memberRepository;
    private final WalletRepository walletRepository;
    private final DividendEntitlementRepository entitlementRepository;
    private final DividendPayoutRepository payoutRepository;

    private final AccountTransactionService accountTransactionService;

    private final StatScoreCalculator statScoreCalculator;
    private final Clock clock;

    /**
     * 경기가 끝난 순간의 배당 대상자와 보유 수량을 확정한다.
     *
     * <p>처리 순서:</p>
     * <ol>
     *   <li>체결과 동시에 실행되지 않도록 선수 행을 잠근다.</li>
     *   <li>현재 보유자를 조회한다.</li>
     *   <li>각 회원의 {@code quantity + lockedQuantity}를
     *       {@code DividendEntitlement.quantityAtFt}로 저장한다.</li>
     * </ol>
     *
     * <p>이 메서드는 배당금을 지급하지 않는다. 지급은 정정 유예가 끝난 뒤
     * {@link #settle(long, long)}에서 처리한다.</p>
     *
     * <p>이미 이 경기·선수의 지급 대상 수량이 저장돼 있으면 다시 조회하거나
     * 덮어쓰지 않는다. 누락 선수 보완을 재시도해도 처음 확정한 수량을 유지한다.</p>
     *
     * @param fixtureId 종료된 경기 ID
     * @param playerId  대상 선수 ID
     */
    @Transactional
    public void onFullTime(long fixtureId, long playerId) {

        /*
            이미 확정한 경기 종료 시점 수량은 다시 계산하지 않는다.
            누락 선수 보완이 재호출되어도 기존 지급 대상 수량을 그대로 사용한다.
         */
        List<DividendEntitlement> existingEntitlementList =
                entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, playerId);
        if (!existingEntitlementList.isEmpty()) {
            log.debug("Dividend entitlement already exists. fixtureId={}, playerId={}",
                    fixtureId, playerId);
            return;
        }

        Player player = playerRepository.findWithLockById(playerId).orElseThrow();
        Fixture fixture = fixtureRepository.findById(fixtureId).orElseThrow();

        Map<Long, Long> memberDividendMap =
                holdingRepository.findHoldersForDividendSnapshot(playerId)
                        .parallelStream()
                        .collect(Collectors.toMap(
                                Holding::getMemberId,
                                holding -> holding.getQuantity() + holding.getLockedQuantity()
                                ));

        List<DividendEntitlement> saveList = memberDividendMap.entrySet().stream()
                .map(entry -> {
                    long memberId = entry.getKey();
                    long quantity = entry.getValue();

                    Member member = memberRepository.getReferenceById(memberId);

                    return DividendEntitlement.builder()
                            .fixture(fixture)
                            .player(player)
                            .member(member)
                            .quantityAtFt(quantity)
                            .build();
                }).toList();

        entitlementRepository.saveAll(saveList);
        log.info("Dividend entitlement snapshot saved. fixtureId={}, playerId={}, holderCount={}",
                fixtureId, playerId, saveList.size());
    }

    /**
     * 선수별 배당 지급 기록이 이미 존재하는지 확인한다.
     *
     * @param fixtureId 경기 ID
     * @param playerId 선수 ID
     * @return 이미 지급을 완료했으면 {@code true}
     */
    @Transactional(readOnly = true)
    public boolean isPlayerSettled(long fixtureId, long playerId) {
        return payoutRepository.existsByFixtureIdAndPlayerId(fixtureId, playerId);
    }

    /**
     * 정정 유예가 끝난 뒤 실제 배당금을 계산하고 지급한다.
     *
     * <p>처리 순서:</p>
     * <ol>
     *   <li>이미 정산한 경기와 선수라면 종료한다.</li>
     *   <li>최종 경기 통계로 점수 {@code S}를 계산한다.</li>
     *   <li>선수의 주당 배당 단위 {@code D}와 홈·원정 난이도 {@code w}를 적용해
     *       주당 배당금을 계산한다.</li>
     *   <li>{@code onFullTime()}에서 저장한 배당 대상자를 조회한다.</li>
     *   <li>{@code 주당 배당금 × quantityAtFt}를 회원별로 지급한다.</li>
     *   <li>지급 결과와 거래 기록을 저장한다.</li>
     * </ol>
     *
     * <p><b>중요:</b> 이 메서드에서는 현재 {@code Holding}을 조회하지 않는다.
     * 경기 종료 후 거래가 발생해도 배당 대상 수량이 바뀌면 안 되기 때문에,
     * {@code DividendEntitlement.quantityAtFt}만 사용한다.</p>
     *
     * @param fixtureId 정산할 경기 ID
     * @param playerId  대상 선수 ID
     */
    @Transactional
    public void settle(long fixtureId, long playerId) {

        if (payoutRepository.existsByFixtureIdAndPlayerId(fixtureId, playerId)) {
            log.debug("Dividend already settled. fixtureId={}, playerId={}", fixtureId, playerId);
            return;
            }

        Instant settlementTime = clock.instant();

        PlayerMatchStat playerMatchStat = playerMatchStatRepository.findByFixtureIdAndPlayerId(fixtureId, playerId)
                .orElseThrow();

        int minutes = playerMatchStat.getMinutes();
        int goals = playerMatchStat.getGoals();
        int assists = playerMatchStat.getAssists();
        int ratingMilli = playerMatchStat.getRatingMilli();
        int redCards = playerMatchStat.getRedCards();

        /*
            2. 최종 경기 통계로 점수 S를 계산한다.
         */

        Stat stat = new Stat(minutes, goals, assists, ratingMilli, redCards);
        long S = statScoreCalculator.calculateMilli(stat).totalMilli();

        /*
            3. 선수의 주당 배당 단위 D와 홈·원정 난이도 w를 적용해 주당 배당금을 계산한다.
                - 계산 후 payoutRepository에 저장
         */

        Player player = playerRepository.findWithLockById(playerId).orElseThrow();
        long D = player.getDividendUnit();

        Fixture fixture = fixtureRepository.findWithLockById(fixtureId).orElseThrow();
        long w = switch (playerMatchStat.getTeamSide()) {
            case HOME -> fixture.getHomeDifficultyWeightMilli();
            case AWAY -> fixture.getAwayDifficultyWeightMilli();
        };

        long adjustedStatScoreMilli = Math.floorDiv(S * w, 1_000L);
        long dividend = Money.dividendPerShareFloorUnit(adjustedStatScoreMilli, D);

        DividendPayout payout = payoutRepository.save(DividendPayout.builder()
                .fixtureId(fixtureId)
                .playerId(playerId)
                .statScoreMilli(S)
                .perShareAmount(dividend)
                .settledAt(settlementTime)
                .build());

        /*
            결장 등으로 주당 배당이 0이면 옮길 금액이 없다.
            지급 기록만 남기고 지갑 입금과 원장 기록은 건너뛴다.
         */
        if (dividend == 0) {
            log.info("Dividend settled with zero per-share amount. fixtureId={}, playerId={}, payoutId={}",
                    fixtureId, playerId, payout.getId());
            return;
        }

        /*
            4. onFullTime()에서 저장한 배당 대상자를 조회한다.
                - 배당 대상자 조회 후 배당 지급
         */
        List<DividendEntitlement> memberList = entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, playerId);

        Map<Member, Long> memberDividendsList = memberList.parallelStream().collect(Collectors.toMap(
                DividendEntitlement::getMember,
                ent -> ent.getQuantityAtFt() * dividend
        ));

        memberDividendsList.entrySet().stream()
                .sorted(Comparator.comparingLong(entry -> entry.getKey().getId()))
                .forEach(entry -> {
                    long memberId = entry.getKey().getId();
                    long amount = entry.getValue();

                    Wallet wallet = walletRepository.findWithLockByMemberId(memberId).orElseThrow();
                    wallet.deposit(amount);
                });

        List<EntryLine> transactionList =
                memberDividendsList.entrySet().parallelStream()
                        .map(target -> {

                            Member member = target.getKey();
                            long amount = target.getValue();

                            return new EntryLine(
                                TransactionReason.DIVIDEND,
                                AccountType.USER,
                                member,
                                player,
                                amount,
                                0);
                        })
                        .collect(Collectors.toCollection(ArrayList::new));

        transactionList.add(new EntryLine(
                TransactionReason.DIVIDEND,
                AccountType.DIVIDEND_POOL,
                null,
                player,
                -memberDividendsList.values().parallelStream()
                        .mapToLong(Long::longValue)
                        .sum(),
                0
        ));

        accountTransactionService.record(payout.getId(), transactionList);
        log.info("Dividend settlement completed. fixtureId={}, playerId={}, payoutId={}, recipientCount={}",
                fixtureId, playerId, payout.getId(), memberDividendsList.size());
    }
}
