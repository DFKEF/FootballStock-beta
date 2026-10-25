package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.*;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.FixtureResponse.DividendPlayer;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.MatchSide;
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
import org.springframework.transaction.annotation.Propagation;

/**
 * 경기 배당의 두 단계를 맡는다 — FT 때 보유 수량과 가계산을 저장하고({@link #onFullTime}),
 * 정정 유예가 끝나면 그 수량으로 지급한다({@link #settle}).
 * <p>
 * <b>왜 두 단계인가</b> — 결과를 본 뒤 사서 배당만 챙기지 못하게 대상 수량은 FT 순간에 고정한다(배당락, D23).
 * 반대로 금액은 득점자 정정 등이 반영된 최종 스탯으로 계산해야 해서 유예 뒤에 정한다.
 * <p>
 * <b>호출하는 곳</b>
 * <ul>
 *   <li>{@code onFullTime}: {@code EventIngestService.onFullTime}(라이브 폴링·리플레이·관리자 FT 입력이 보내는 경기 종료 신호),
 *       {@code FixtureSettlementService}(종료 뒤 누락 선수 보완)</li>
 *   <li>{@code settle}·{@code isPlayerSettled}: {@code FixtureSettlementService}(유예가 지난 경기 정산·누락 선수 보완)</li>
 * </ul>
 * 변경은 경기 → 선수 순서로 잠그고, 상태·수량·결과를 호출자의 경기 트랜잭션에서 반영한다.
 * 공개 조회 {@link #getFixtureDividends}는 저장된 결과만 읽으며 계산·지급하지 않는다.
 * 실제 경기 배당에는 리그 강도 {@code c}를 쓰지 않는다(D41).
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
    private final FixtureListedPlayerRepository fixtureListedPlayerRepository;

    /**
     * 경기 명단의 저장된 가계산·확정 결과를 조회한다. 조회 중 재계산·저장·지급하지 않는다.
     * <p>FT 전에는 빈 목록이며, 종료 후 결과 행이 없는 선수의 점수·금액은 null이다.
     * <p><b>흐름</b>
     * <ol>
     *   <li>경기 상태를 확인하고 FT 전이면 종료한다.</li>
     *   <li>명단·선수·저장 스탯·배당 결과를 각각 한 번에 읽는다.</li>
     *   <li>선수 ID 순서대로 저장 결과와 표시 정보를 응답으로 옮긴다.</li>
     * </ol>
     * <p><b>호출하는 곳</b>: {@code FixtureController.getFixtureDividends}({@code GET /api/fixtures/{fixtureId}/dividend}).
     *
     * @param fixtureId 조회할 경기 ID
     * @return 명단 선수별 스탯·저장된 배당 결과. FT 전에는 빈 목록
     */
    @Transactional(readOnly = true)
    public List<DividendPlayer> getFixtureDividends(long fixtureId) {
        /*
            1단계: 경기 상태를 확인한다. FT 전에는 즉석 예상액을 제공하지 않는다
         */
            Fixture fixture = fixtureRepository.findById(fixtureId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));
            FixtureStatus fixtureStatus = fixture.getStatus();

            if (fixtureStatus != FixtureStatus.FINISHED
                    && fixtureStatus != FixtureStatus.SETTLEMENT_HELD
                    && fixtureStatus != FixtureStatus.SETTLEMENT_CANCELED
                    && fixtureStatus != FixtureStatus.SETTLED) {
                return List.of();
            }

            // 명단·선수·최신 저장 스탯·배당 결과를 각각 일괄 조회한다.
            List<FixtureListedPlayer> roster = fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(fixtureId);
            List<Long> playerIds = roster.stream()
                    .map(FixtureListedPlayer::getPlayerId)
                    .toList();

            Map<Long, Player> players = playerRepository.findAllById(playerIds).stream()
                    .collect(Collectors.toMap(Player::getId, player -> player));
            Map<Long, PlayerMatchStat> stats = playerMatchStatRepository.findByFixtureIdAndPlayerIdIn(fixtureId, playerIds).stream()
                    .collect(Collectors.toMap(PlayerMatchStat::getPlayerId, stat -> stat));
            Map<Long, DividendPayout> payouts = payoutRepository.findByFixtureId(fixtureId).stream()
                    .collect(Collectors.toMap(DividendPayout::getPlayerId, payout -> payout));

        /*
            2단계: ORM 값은 트랜잭션 스레드에서 응답으로 옮긴다. 점수·금액은 저장 결과만 쓴다
         */
            return roster.stream().map(entry -> {
                Player player = players.get(entry.getPlayerId());
                if (player == null) {
                    throw new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
                }

                PlayerMatchStat stat = stats.get(entry.getPlayerId());
                MatchSide teamSide = stat == null ? entry.getTeamSide() : stat.getTeamSide();
                Long weight = switch (teamSide) {
                    case HOME -> fixture.getHomeDifficultyWeightMilli();
                    case AWAY -> fixture.getAwayDifficultyWeightMilli();
                };
                // 스탯이 없으면 스탯 칸을, 배당 결과 행이 없으면 점수·금액·완료 시각을 null로 둔다.
                DividendPayout payout = payouts.get(player.getId());
                return new DividendPlayer(
                        player.getId(),
                        player.getName(),
                        teamSide,
                        stat == null ? null : stat.getMinutes(),
                        stat == null ? null : stat.getGoals(),
                        stat == null ? null : stat.getAssists(),
                        stat == null ? null : stat.getRatingMilli(),
                        stat == null ? null : stat.getRedCards(),
                        payout == null ? null : payout.getStatScoreMilli(),
                        player.getDividendUnit(),
                        weight,
                        payout == null ? null : payout.getPerShareAmount(),
                        fixtureStatus,
                        payout == null ? null : payout.getSettledAt());
            }).toList();
    }

    /**
     * 경기가 끝난 순간의 배당 대상 수량을 확정하고 계산 가능한 가계산을 저장한다.
     *
     * <p>처리 순서:</p>
     * <ol>
     *   <li>경기 → 선수 순서로 잠근다.</li>
     *   <li>현재 보유자를 조회한다.</li>
     *   <li>각 회원의 {@code quantity + lockedQuantity}를
     *       {@code DividendEntitlement.quantityAtFt}로 저장한다.</li>
     *   <li>가계산은 완료 시각 없이 저장하며 실제 0원과 계산 불가를 구분한다.</li>
     * </ol>
     *
     * <p>이 메서드는 배당금을 지급하지 않는다. 지급은 정정 유예가 끝난 뒤
     * {@link #settle(long, long)}에서 처리한다.</p>
     *
     * <p>이미 이 경기·선수의 지급 대상 수량이 저장돼 있으면 다시 조회하거나
     * 덮어쓰지 않는다. 누락 선수 보완을 재시도해도 처음 확정한 수량을 유지한다.</p>
     * <p>기존 명단의 빈 수량도 FT 보유자 0명이다. 반복 FT는 경기 상태 가드로 종료하며,
     * 보완 호출은 새로 명단을 추가한 선수에만 한정한다.</p>
     *
     * @param fixtureId 종료된 경기 ID
     * @param playerId  대상 선수 ID
     */
    @Transactional
    public void onFullTime(long fixtureId, long playerId) {

        // 경기 잠금을 먼저 얻고 선수 잠금을 뒤에 얻는다. FT 상태·수량·가계산은 함께 커밋한다.
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));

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

        // 체결·취소와 같은 선수 행 락 — 스냅샷을 뜨는 동안 이 종목 보유량이 바뀌지 않게 한다.
        Player player = playerRepository.findWithLockById(playerId).orElseThrow();

        // FT 당시 저장 스탯으로 가계산만 저장한다. 지급 완료 시각·현금·거래 기록은 변경하지 않는다.
        saveProvisionalDividend(fixture, player);

        // 회원 ID → FT 시점 보유 주식 수(quantity + lockedQuantity). 값은 배당금이 아니라 주식 수다.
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

                    // FK만 채우면 되므로 SELECT 없이 참조 프록시만 얻는다.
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
     * 선수별 배당 결과에 완료 시각이 있는지 확인한다. 가계산 행 존재는 완료가 아니다.
     * <p>
     * <b>호출하는 곳</b> — {@code FixtureSettlementService}의 누락 선수 보완(이미 지급했으면 기존 결과를 유지하고 끝낸다).
     *
     * @param fixtureId 경기 ID
     * @param playerId 선수 ID
     * @return 이미 지급을 완료했으면 {@code true}
     */
    @Transactional(readOnly = true)
    public boolean isPlayerSettled(long fixtureId, long playerId) {
        return payoutRepository.findByFixtureIdAndPlayerId(fixtureId, playerId)
                .map(payout -> payout.getSettledAt() != null)
                .orElse(false);
    }

    /**
     * 스탯 저장·기존 명단 보완의 트랜잭션에서 선수 한 명의 가계산을 갱신한다.
     * 경기 → 선수 순서로 잠그며 FT 수량·현금·거래 기록은 변경하지 않는다.
     * <p>{@code MANDATORY}라 호출자의 트랜잭션이 없으면 실패한다. 스탯 저장과 가계산이 따로 커밋되지 않게 하려는 것이다.
     * <p><b>호출하는 곳</b>: {@code StatIngestService}(스탯 저장 직후, 명단 선수 ID 오름차순),
     * {@code FixtureSettlementService.supplementPlayer}(이미 명단에 있던 선수 보완).
     *
     * @param fixtureId 내부 경기 ID
     * @param playerId 내부 선수 ID
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refreshProvisionalDividend(long fixtureId, long playerId) {
        // 종료·보류 경기만 가계산한다. 경기 중·정산 완료·취소 경기는 그대로 둔다.
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));
        if (fixture.getStatus() != FixtureStatus.FINISHED
                && fixture.getStatus() != FixtureStatus.SETTLEMENT_HELD) {
            log.debug("Provisional dividend refresh skipped: fixture is not finished. fixtureId={}, playerId={}, status={}",
                    fixtureId, playerId, fixture.getStatus());
            return;
        }
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        saveProvisionalDividend(fixture, player);
    }

    /**
     * odds 저장 트랜잭션에서 경기 명단의 가계산만 선수 ID 오름차순으로 갱신한다.
     * <p>FT 뒤에 odds가 들어와 난이도 w가 정해지면, 그때까지 계산하지 못한 가계산을 채운다.
     * <p><b>호출하는 곳</b>: {@code FixtureSaveService}의 odds 저장(API·관리자 입력 두 경로).
     *
     * @param fixtureId 내부 경기 ID
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void refreshFixtureProvisionalDividends(long fixtureId) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));
        if (fixture.getStatus() != FixtureStatus.FINISHED
                && fixture.getStatus() != FixtureStatus.SETTLEMENT_HELD) {
            log.debug("Fixture provisional dividends skipped: fixture is not finished. fixtureId={}, status={}",
                    fixtureId, fixture.getStatus());
            return;
        }
        // 선수 락과 ORM 변경은 병렬로 처리하지 않는다.
        for (FixtureListedPlayer listedPlayer : fixtureListedPlayerRepository
                .findByFixtureIdOrderByPlayerIdAsc(fixtureId)) {
            Player player = playerRepository.findWithLockById(listedPlayer.getPlayerId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
            saveProvisionalDividend(fixture, player);
        }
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
     *   <li>{@code 주당 배당금 × quantityAtFt}를 회원별로 지급한다. 지급 전에 탈퇴한 회원은 건너뛴다.</li>
     *   <li>같은 결과 행을 확정하고 거래 기록을 저장한다. 둘 중 실패하면 지급까지 롤백한다.</li>
     *   <li>실제로 지급한 회원별 금액을 돌려준다.</li>
     * </ol>
     *
     * <p><b>중요:</b> 이 메서드에서는 현재 {@code Holding}을 조회하지 않는다.
     * 경기 종료 후 거래가 발생해도 배당 대상 수량이 바뀌면 안 되기 때문에,
     * {@code DividendEntitlement.quantityAtFt}만 사용한다.</p>
     *
     * <p><b>왜 금액을 돌려주나</b>: 배당 알림은 회원·경기당 한 건이라, 호출부가 선수별 지급액을 회원별로 모아야 한다.
     * 이미 정산했거나 주당 배당이 0이거나 받을 회원이 없으면 빈 Map이다.
     * <p><b>호출하는 곳</b>: {@code FixtureSettlementService.settleFixture}(경기 정산), 같은 서비스의 보완 지급(정산이 끝난 경기).
     *
     * @param fixtureId 정산할 경기 ID
     * @param playerId  대상 선수 ID
     * @return 회원 ID별 실제 지급액(unit). 지급이 없으면 빈 Map
     */
    @Transactional
    public Map<Long, Long> settle(long fixtureId, long playerId) {

        // 스탯·배당을 읽기 전에 경기 잠금을 얻고 완료 여부를 다시 확인한다.
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new BusinessException(ErrorCode.FIXTURE_NOT_FOUND));
        DividendPayout payout = payoutRepository.findByFixtureIdAndPlayerId(fixtureId, playerId).orElse(null);
        if (payout != null && payout.getSettledAt() != null) {
            log.debug("Dividend already settled. fixtureId={}, playerId={}", fixtureId, playerId);
            return Map.of();
        }
        // 보류·취소된 경기는 지급하지 않는다. 가계산 결과는 그대로 남는다.
        if (fixture.getStatus() == FixtureStatus.SETTLEMENT_HELD
                || fixture.getStatus() == FixtureStatus.SETTLEMENT_CANCELED) {
            log.info("Dividend settlement skipped: fixture is held or canceled. fixtureId={}, playerId={}, status={}",
                    fixtureId, playerId, fixture.getStatus());
            return Map.of();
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
        // S × 1,000. 성분을 합한 뒤 음수면 0으로 자른 최종 점수다.
        long S = statScoreCalculator.calculateMilli(stat).totalMilli();

        /*
            3. 선수의 주당 배당 단위 D와 홈·원정 난이도 w를 적용해 주당 배당금을 계산한다.
                - 계산 후 payoutRepository에 저장
         */

        Player player = playerRepository.findWithLockById(playerId).orElseThrow();
        long D = player.getDividendUnit();

        // 홈·원정 w는 odds를 받을 때 경기 행에 동결해 둔 값이다. 선수가 뛴 쪽(teamSide)의 값을 고른다.
        long w = switch (playerMatchStat.getTeamSide()) {
            case HOME -> fixture.getHomeDifficultyWeightMilli();
            case AWAY -> fixture.getAwayDifficultyWeightMilli();
        };

        // S와 w가 둘 다 ×1,000이라 곱한 뒤 1,000으로 나눠 다시 ×1,000 스케일로 맞춘다(내림).
        // 주당 배당(unit) = (S × w) × D, 내림.
        long dividend = calculatePerShareAmount(S, w, D);

        if (payout == null) {
            payout = payoutRepository.save(DividendPayout.builder()
                    .fixtureId(fixtureId)
                    .playerId(playerId)
                    .statScoreMilli(S)
                    .perShareAmount(dividend)
                    .build());
        }

        /*
            결장 등으로 주당 배당이 0이면 옮길 금액이 없다.
            지급 기록만 남기고 지갑 입금과 거래 기록 기록은 건너뛴다.
         */
        if (dividend == 0) {
            payout.completeSettlement(S, dividend, settlementTime);
            log.info("Dividend settled with zero per-share amount. fixtureId={}, playerId={}, payoutId={}",
                    fixtureId, playerId, payout.getId());
            return Map.of();
        }

        /*
            4. onFullTime()에서 저장한 배당 대상자를 조회한다.
                - 배당 대상자 조회 후 배당 지급
         */
        List<DividendEntitlement> memberList = entitlementRepository.findByFixtureIdAndPlayerId(fixtureId, playerId);

        // 회원 → 지급액(unit) = FT 보유 수량 × 주당 배당. 지금의 Holding은 다시 보지 않는다.
        Map<Member, Long> memberDividendsList = memberList.parallelStream().collect(Collectors.toMap(
                DividendEntitlement::getMember,
                ent -> ent.getQuantityAtFt() * dividend
        ));

        // 지갑 행 락을 회원 ID 오름차순으로 잡아 다른 트랜잭션과 서로 기다리는 교착을 피한다.
        List<Member> withdrawnMembers = new ArrayList<>();
        memberDividendsList.entrySet().stream()
                .sorted(Comparator.comparingLong(entry -> entry.getKey().getId()))
                .forEach(entry -> {
                    long memberId = entry.getKey().getId();
                    long amount = entry.getValue();

                    Wallet wallet = walletRepository.findWithLockByMemberId(memberId).orElseThrow();

                    // FT 수량은 보존하되 지급 전에 탈퇴한 회원의 지갑·거래 기록에는 지급하지 않는다.
                    if (memberRepository.isWithdrawnWithLock(memberId)) {
                        withdrawnMembers.add(entry.getKey());
                    } else {
                        wallet.deposit(amount);
                    }
                });

        // 탈퇴한 회원은 거래 기록·지급 결과에서도 뺀다. 남은 회원이 없으면 기록할 것이 없다.
        withdrawnMembers.forEach(memberDividendsList::remove);
        log.debug("Dividend recipients checked for withdrawal. fixtureId={}, playerId={}, skippedWithdrawnCount={}",
                fixtureId, playerId, withdrawnMembers.size());

        if (memberDividendsList.isEmpty()) {
            payout.completeSettlement(S, dividend, settlementTime);
            return Map.of();
        }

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

        // 반대편 한 줄: DIVIDEND_POOL에서 지급 총액만큼 빠진다(새로 발행된 돈). 이 줄로 묶음 합계가 0이 된다.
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

        // 같은 가계산 ID를 확정하고 거래 기록에 연결한다. 뒤의 기록 실패 시 완료 표시·입금도 롤백한다.
        payout.completeSettlement(S, dividend, settlementTime);
        accountTransactionService.record(payout.getId(), transactionList);
        log.info("Dividend settlement completed. fixtureId={}, playerId={}, payoutId={}, recipientCount={}",
                fixtureId, playerId, payout.getId(), memberDividendsList.size());
        // 실제 지갑·거래 기록 반영을 마친 금액만 경기 단위 알림 집계에 반환한다.
        return memberDividendsList.entrySet().stream().collect(Collectors.toMap(
                entry -> entry.getKey().getId(), Map.Entry::getValue));
    }

    /*
        PRIVATE
     */

    /**
     * 정산·FT 가계산·정정 갱신에서 쓰는 동일한 정수 내림 공식.
     * <p>주당 배당(unit) = floor(S × w ÷ 1,000) × D를 내림한 값. S·w는 ×1,000 스케일이다.
     * 호출: {@link #settle}, {@link #saveProvisionalDividend}.
     */
    private long calculatePerShareAmount(long score, long weight, long dividendUnit) {
        long adjustedStatScoreMilli = Math.floorDiv(Math.multiplyExact(score, weight), 1_000L);
        return Money.dividendPerShareFloorUnit(adjustedStatScoreMilli, dividendUnit);
    }

    /**
     * 잠근 경기·선수의 최신 자료로 같은 가계산 행을 갱신한다. 결측·완료·취소 결과는 보존한다.
     *
     * <p><b>저장하지 않고 끝나는 경우</b>
     * <ul>
     *   <li>경기가 종료·보류 상태가 아니다.</li>
     *   <li>이미 완료 시각이 있는 결과다. 지급이 끝난 금액은 바꾸지 않는다.</li>
     *   <li>저장된 스탯이 없다. 0점으로 바꾸지 않고 결과 행을 만들지 않는다.</li>
     *   <li>선수가 뛴 쪽의 난이도 w가 아직 없다(odds 미수집).</li>
     * </ul>
     *
     * <p><b>호출하는 곳</b>: {@link #onFullTime}, {@link #refreshProvisionalDividend}, {@link #refreshFixtureProvisionalDividends}.
     */
    private void saveProvisionalDividend(Fixture fixture, Player player) {
        /*
            1단계: 종료·보류 경기이고, 아직 지급하지 않은 결과일 때만 계속한다
         */
        if (fixture.getStatus() != FixtureStatus.FINISHED
                && fixture.getStatus() != FixtureStatus.SETTLEMENT_HELD) {
            return;
        }
        DividendPayout payout = payoutRepository.findByFixtureIdAndPlayerId(fixture.getId(), player.getId())
                .orElse(null);
        if (payout != null && payout.getSettledAt() != null) {
            log.debug("Provisional dividend skipped: already settled. fixtureId={}, playerId={}, payoutId={}",
                    fixture.getId(), player.getId(), payout.getId());
            return;
        }

        /*
            2단계: 저장 스탯과 선수가 뛴 쪽의 난이도 w가 모두 있어야 계산한다
         */
        PlayerMatchStat stat = playerMatchStatRepository.findByFixtureIdAndPlayerId(fixture.getId(), player.getId())
                .orElse(null);
        if (stat == null) {
            log.debug("Provisional dividend skipped: stat missing. fixtureId={}, playerId={}",
                    fixture.getId(), player.getId());
            return;
        }
        Long weight = switch (stat.getTeamSide()) {
            case HOME -> fixture.getHomeDifficultyWeightMilli();
            case AWAY -> fixture.getAwayDifficultyWeightMilli();
        };
        if (weight == null) {
            log.debug("Provisional dividend skipped: difficulty weight missing. fixtureId={}, playerId={}, teamSide={}",
                    fixture.getId(), player.getId(), stat.getTeamSide());
            return;
        }

        /*
            3단계: 정산과 같은 공식으로 점수와 주당 배당을 계산해, 결과 행이 없으면 만들고 있으면 덮어쓴다.
                  완료 시각은 비워 둔다. 지급과 완료 표시는 settle에서만 한다
         */
        long score = statScoreCalculator.calculateMilli(new Stat(
                stat.getMinutes(),
                stat.getGoals(),
                stat.getAssists(),
                stat.getRatingMilli(),
                stat.getRedCards())).totalMilli();
        long amount = calculatePerShareAmount(score, weight, player.getDividendUnit());
        log.info("Provisional dividend saved. fixtureId={}, playerId={}, statScoreMilli={}, perShareAmount={}, created={}",
                fixture.getId(), player.getId(), score, amount, payout == null);
        if (payout == null) {
            payout = DividendPayout.builder()
                    .fixtureId(fixture.getId())
                    .playerId(player.getId())
                    .statScoreMilli(score)
                    .perShareAmount(amount)
                    .build();
            payoutRepository.save(payout);
        } else {
            payout.updateProvisional(score, amount);
        }
    }
}
