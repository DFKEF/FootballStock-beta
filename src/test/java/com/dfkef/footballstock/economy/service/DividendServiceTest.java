package com.dfkef.footballstock.economy.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.DividendEntitlement;
import com.dfkef.footballstock.economy.domain.DividendPayout;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * {@link DividendService} — 5단계 배당 스냅샷·정산의 TDD 명세.
 * <p>
 * 구현에 필요한 저장소와 거래 기록 기록 서비스는 생성자에 준비되어 있다. 아래 핵심 규칙은
 * {@link DividendService} 구현과 함께 테스트로 고정한다.
 * <p>
 * <b>추가할 케이스 (시그니처 확정 후 — 오라클 손계산까지 준비된 상태):</b>
 * <ul>
 *   <li><b>onFullTime 스냅샷 기준 (S7·D23):</b> FT 시점 보유자별
 *       {@code quantity + lockedQuantity}로 dividend_entitlement 생성.
 *       예약은 소유권 이전이 아니므로, 10주 전부를 매도 호가에 걸어
 *       {@code quantity=0, lockedQuantity=10}인 보유자도 10주로 스냅샷되어야 한다.
 *       국고(시스템 계좌) 보유량은 제외 — HoldingRepository 주입 후 작성
 *   <li><b>주당 배당 = S×D×w 내림 (D22·D36, FORMULAS §5):</b> 홀란드 실측 오라클 —
 *       S=30,600milli, 소속팀(홈) w=500milli, D=4,000unit일 때
 *       {@code 30,600 × 500 ÷ 1,000 = 15,300milli} → {@code ⌊15,300 × 4,000 ÷ 1,000⌋
 *       = 61,200unit}(61.2pt/주). SCENARIOS S8 오라클 — S=18,000milli, w=1,300milli,
 *       D=3,125unit → {@code 23,400milli} → {@code 73,125unit}(73.1pt/주),
 *       10주 보유자 지급액 731,250unit
 *   <li><b>선수 소속팀 쪽 w 선택 (D36):</b> fixture에 스냅샷된 홈/원정 w 중
 *       소속팀 것만 적용 — 원정 소속 선수에 homeWeightMilli를 쓰면 빨간불이 나는 케이스
 *   <li><b>스냅샷 기준으로만 지급 (D23 배당락):</b> FT 이후 매수자(스냅샷에 없는 회원)는
 *       지급 대상에서 제외 — entitlement 목록에 없는 보유자가 지급 행에 나타나면 실패
 *   <li><b>지급은 거래 기록과 한 몸 (D14·D24):</b> AccountTransactionService.record가
 *       DIVIDEND_POOL 음수 1행 + 보유자별 양수 행으로 호출되는지 mock verify —
 *       그룹 Σcash=0, reason=DIVIDEND, refId=dividend_payout.id. 잔차는 풀 귀속
 *   <li><b>S는 {@code player_match_stat}으로 계산 (D45):</b> 이벤트를 집계하지 않는다 —
 *       스탯 행 없이 이벤트만으로 S를 만들려 하면 실패
 *   <li><b>DividendPayout 저장 필드:</b> statScoreMilli·perShareAmount·
 *       settledAt(주입된 Clock 시각) 검증
 * </ul>
 * {@code DividendEntitlement}와 {@code DividendPayout}은 도메인 builder로 생성하고,
 * 저장소에서 읽는 {@code Fixture}는 필요한 getter만 mock으로 준비한다.
 */
class DividendServiceTest {

    @Test
    void previewUsesStoredRosterStatsWithoutPaying() {
        Fixture fixture = mock(Fixture.class);
        when(fixtureRepository.findById(1L)).thenReturn(Optional.of(fixture));
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(10L);
        when(player.getName()).thenReturn("Player");
        when(player.getDividendUnit()).thenReturn(4_000L);
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(500L);
        when(fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(1L)).thenReturn(List.of(
                com.dfkef.footballstock.feed.domain.FixtureListedPlayer.builder()
                        .fixtureId(1L).playerId(10L).teamSide(MatchSide.HOME).externalTeamId(30L).build()));
        when(playerRepository.findAllById(List.of(10L))).thenReturn(List.of(player));
        when(playerMatchStatRepository.findByFixtureIdAndPlayerIdIn(1L, List.of(10L)))
                .thenReturn(List.of(matchStat(MatchSide.HOME, 89, 3, 0, 9_300, 0)));

        var preview = service.getFixtureDividendPreview(1L);
        assertEquals(30_600L, preview.getFirst().statScoreMilli());
        assertEquals(61_200L, preview.getFirst().perShareAmountUnit());
        verifyNoInteractions(walletRepository, payoutRepository, accountTransactionService, entitlementRepository);
    }

    @Test
    void previewKeepsUncollectedStatsUnknown() {
        Fixture fixture = mock(Fixture.class);
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(10L);
        when(player.getDividendUnit()).thenReturn(120L);
        when(fixtureRepository.findById(1L)).thenReturn(Optional.of(fixture));
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(1_000L);
        when(fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(1L)).thenReturn(List.of(
                com.dfkef.footballstock.feed.domain.FixtureListedPlayer.builder()
                        .fixtureId(1L).playerId(10L).teamSide(MatchSide.HOME).externalTeamId(30L).build()));
        when(playerRepository.findAllById(List.of(10L))).thenReturn(List.of(player));

        var preview = service.getFixtureDividendPreview(1L).getFirst();
        org.junit.jupiter.api.Assertions.assertNull(preview.minutes());
        org.junit.jupiter.api.Assertions.assertNull(preview.statScoreMilli());
        org.junit.jupiter.api.Assertions.assertNull(preview.perShareAmountUnit());
        verifyNoInteractions(walletRepository, payoutRepository, accountTransactionService, entitlementRepository);
    }

    private static final Instant FIXED_NOW = Instant.parse("2026-07-23T12:00:00Z");

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository fixtureListedPlayerRepository =
            mock(com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository.class);
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final PlayerMatchStatRepository playerMatchStatRepository = mock(PlayerMatchStatRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final DividendEntitlementRepository entitlementRepository = mock(DividendEntitlementRepository.class);
    private final DividendPayoutRepository payoutRepository = mock(DividendPayoutRepository.class);
    private final AccountTransactionService accountTransactionService = mock(AccountTransactionService.class);

    private final DividendService service = new DividendService(
            playerRepository,
            fixtureRepository,
            playerMatchStatRepository,
            holdingRepository,
            memberRepository,
            walletRepository,
            entitlementRepository,
            payoutRepository,
            accountTransactionService,
            new StatScoreCalculator(),   // 순수 계산기 — mock 불필요
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC), fixtureListedPlayerRepository);

    @Test
    @DisplayName("이중 정산 방지: 이미 정산된 선수·경기면 예외 없이 스킵하고 아무것도 저장하지 않는다 (§5)")
    void settleSkipsWhenAlreadySettled() {
        // 스케줄러 재시작·중복 트리거로 settle이 두 번 불리는 상황 재현.
        // UNIQUE(fixture_id, player_id)가 DB에서 최후 방어하지만(S8), 서비스는
        // 그 전에 exists 확인으로 조용히 스킵해야 한다 — 두 번째 호출이 예외로
        // 터지면 정상 재시도 경로까지 같이 죽는다.
        when(payoutRepository.existsByFixtureIdAndPlayerId(1L, 10L)).thenReturn(true);

        assertDoesNotThrow(() -> service.settle(1L, 10L));

        verify(payoutRepository).existsByFixtureIdAndPlayerId(1L, 10L);
        verify(payoutRepository, never()).save(any());
        verify(payoutRepository, never()).saveAll(any());
        verifyNoInteractions(playerRepository, fixtureRepository, entitlementRepository,
                walletRepository, accountTransactionService);
    }

    @Test
    @DisplayName("FT 스냅샷은 매도 주문에 잠긴 수량까지 현재 보유자의 권리로 저장한다")
    void snapshotsAvailableAndLockedSharesAtFullTime() {
        Player player = mock(Player.class);
        Fixture fixture = mock(Fixture.class);
        Holding holding = mock(Holding.class);
        Member member = mock(Member.class);
        when(playerRepository.findWithLockById(10L)).thenReturn(Optional.of(player));
        when(fixtureRepository.findById(1L)).thenReturn(Optional.of(fixture));
        when(holdingRepository.findHoldersForDividendSnapshot(10L)).thenReturn(List.of(holding));
        when(holding.getMemberId()).thenReturn(20L);
        when(holding.getQuantity()).thenReturn(7L);
        when(holding.getLockedQuantity()).thenReturn(3L);
        when(memberRepository.getReferenceById(20L)).thenReturn(member);

        service.onFullTime(1L, 10L);

        ArgumentCaptor<List<DividendEntitlement>> entitlementCaptor = listCaptor();
        verify(entitlementRepository).saveAll(entitlementCaptor.capture());
        DividendEntitlement entitlement = entitlementCaptor.getValue().getFirst();
        assertEquals(fixture, entitlement.getFixture());
        assertEquals(player, entitlement.getPlayer());
        assertEquals(member, entitlement.getMember());
        assertEquals(10L, entitlement.getQuantityAtFt());
        verifyNoInteractions(walletRepository, payoutRepository, accountTransactionService);
    }

    @Test
    @DisplayName("반복 FT는 처음 저장한 보유량을 다시 계산하거나 덮어쓰지 않는다")
    void repeatedFullTimePreservesFirstEntitlementSnapshot() {
        DividendEntitlement existing = mock(DividendEntitlement.class);
        when(entitlementRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(List.of(existing));

        service.onFullTime(1L, 10L);

        verify(entitlementRepository, never()).saveAll(any());
        verifyNoInteractions(holdingRepository, playerRepository, fixtureRepository);
    }

    @Test
    @DisplayName("FT 권리 10주와 주당 120으로 1,200을 한 번만 지급하고 현재 보유량은 읽지 않는다")
    void paysFinalDividendFromFtQuantityOnlyOnce() {
        List<DividendPayout> savedPayoutList = new ArrayList<>();
        Member member = mock(Member.class);
        Wallet wallet = mock(Wallet.class);
        DividendEntitlement entitlement = mock(DividendEntitlement.class);
        Player player = mock(Player.class);
        Fixture fixture = mock(Fixture.class);
        when(member.getId()).thenReturn(20L);
        when(entitlement.getMember()).thenReturn(member);
        when(entitlement.getQuantityAtFt()).thenReturn(10L);
        when(player.getDividendUnit()).thenReturn(120L);
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(1_000L);
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(matchStat(MatchSide.HOME, 90, 0, 0, 6_500, 0)));
        when(playerRepository.findWithLockById(10L)).thenReturn(Optional.of(player));
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));
        when(payoutRepository.existsByFixtureIdAndPlayerId(1L, 10L))
                .thenAnswer(invocation -> !savedPayoutList.isEmpty());
        when(payoutRepository.save(any(DividendPayout.class)))
                .thenAnswer(invocation -> {
                    DividendPayout payout = invocation.getArgument(0);
                    savedPayoutList.add(payout);
                    return payout;
                });
        when(entitlementRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(List.of(entitlement));
        when(walletRepository.findWithLockByMemberId(20L)).thenReturn(Optional.of(wallet));

        service.settle(1L, 10L);
        service.settle(1L, 10L);

        // 독립 오라클: 출전 기본점 1,000 × 난이도 1,000 / 1,000 × D 120 / 1,000 = 주당 120.
        // FT 수량 10주이므로 최종 지급은 10 × 120 = 1,200이며 현재 보유량은 조회하지 않는다.
        verify(wallet, times(1)).deposit(1_200L);
        verify(payoutRepository, times(1)).save(any(DividendPayout.class));
        verify(accountTransactionService, times(1)).record(any(), any());
        verifyNoInteractions(holdingRepository);
    }

    @Test
    @DisplayName("정산은 FT 권리 수량과 선수 쪽 난이도로 배당을 계산해 균형 거래 기록을 기록한다")
    void settlesFromEntitlementUsingThePlayersMatchSide() {
        Member member = mock(Member.class);
        Wallet wallet = mock(Wallet.class);
        DividendEntitlement entitlement = mock(DividendEntitlement.class);
        givenSettlement(member, wallet, entitlement, MatchSide.HOME, 500L, 1_300L, 2L);

        service.settle(1L, 10L);

        verify(wallet).deposit(36_000L);
        ArgumentCaptor<List<EntryLine>> lineCaptor = entryLineCaptor();
        verify(accountTransactionService).record(any(), lineCaptor.capture());
        List<EntryLine> lines = lineCaptor.getValue();
        assertEquals(2, lines.size());
        assertEquals(0L, lines.stream().mapToLong(EntryLine::cashDelta).sum());
        assertTrue(lines.stream().allMatch(line -> line.reason() == TransactionReason.DIVIDEND));
        assertTrue(lines.stream().anyMatch(line ->
                line.accountType() == AccountType.USER && line.cashDelta() == 36_000L));
        assertTrue(lines.stream().anyMatch(line ->
                line.accountType() == AccountType.DIVIDEND_POOL && line.cashDelta() == -36_000L));
    }

    @Test
    @DisplayName("결장으로 주당 배당이 0이어도 지급 대상 처리를 끝낸다")
    void settlesZeroDividendWithoutDepositingZero() {
        Member member = mock(Member.class);
        Wallet wallet = Wallet.createEmpty(20L);
        DividendEntitlement entitlement = mock(DividendEntitlement.class);
        givenSettlement(member, wallet, entitlement, MatchSide.HOME, 500L, 1_300L, 10L);
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(matchStat(MatchSide.HOME, 0, 0, 0, 6_500, 0)));

        assertDoesNotThrow(() -> service.settle(1L, 10L));

        assertEquals(0L, wallet.getBalance());
        verify(payoutRepository).save(any(DividendPayout.class));
        verifyNoInteractions(accountTransactionService);
    }

    private void givenSettlement(
            Member member,
            Wallet wallet,
            DividendEntitlement entitlement,
            MatchSide teamSide,
            long homeWeightMilli,
            long awayWeightMilli,
            long quantityAtFt
    ) {
        Player player = mock(Player.class);
        Fixture fixture = mock(Fixture.class);
        when(member.getId()).thenReturn(20L);
        when(entitlement.getMember()).thenReturn(member);
        when(entitlement.getQuantityAtFt()).thenReturn(quantityAtFt);
        when(player.getDividendUnit()).thenReturn(4_000L);
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(homeWeightMilli);
        when(fixture.getAwayDifficultyWeightMilli()).thenReturn(awayWeightMilli);
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(matchStat(teamSide, 90, 1, 0, 6_500, 0)));
        when(playerRepository.findWithLockById(10L)).thenReturn(Optional.of(player));
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));
        when(payoutRepository.save(any(DividendPayout.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(entitlementRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(List.of(entitlement));
        when(walletRepository.findWithLockByMemberId(20L)).thenReturn(Optional.of(wallet));
    }

    private PlayerMatchStat matchStat(
            MatchSide teamSide,
            int minutes,
            int goals,
            int assists,
            int ratingMilli,
            int redCards
    ) {
        return PlayerMatchStat.builder()
                .fixtureId(1L)
                .playerId(10L)
                .minutes(minutes)
                .goals(goals)
                .assists(assists)
                .ratingMilli(ratingMilli)
                .redCards(redCards)
                .teamSide(teamSide)
                .build();
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<DividendEntitlement>> listCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<EntryLine>> entryLineCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }
}
