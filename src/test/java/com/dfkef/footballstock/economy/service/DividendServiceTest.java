package com.dfkef.footballstock.economy.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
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
import com.dfkef.footballstock.feed.domain.FixtureStatus;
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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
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
    void returnsNoDividendBeforeFullTimeWithoutCalculating() {
        Fixture fixture = mock(Fixture.class);
        when(fixture.getStatus()).thenReturn(FixtureStatus.LIVE);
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

        var preview = service.getFixtureDividends(1L);
        assertTrue(preview.isEmpty());
        verify(statScoreCalculator, never()).calculateMilli(any());
        verifyNoInteractions(walletRepository, payoutRepository, accountTransactionService, entitlementRepository);
    }

    @Test
    void returnsNoDividendBeforeFullTimeWithMissingStats() {
        Fixture fixture = mock(Fixture.class);
        when(fixture.getStatus()).thenReturn(FixtureStatus.LIVE);
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(10L);
        when(player.getDividendUnit()).thenReturn(120L);
        when(fixtureRepository.findById(1L)).thenReturn(Optional.of(fixture));
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(1_000L);
        when(fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(1L)).thenReturn(List.of(
                com.dfkef.footballstock.feed.domain.FixtureListedPlayer.builder()
                        .fixtureId(1L).playerId(10L).teamSide(MatchSide.HOME).externalTeamId(30L).build()));
        when(playerRepository.findAllById(List.of(10L))).thenReturn(List.of(player));

        var preview = service.getFixtureDividends(1L);
        assertTrue(preview.isEmpty());
        verify(statScoreCalculator, never()).calculateMilli(any());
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
    private final StatScoreCalculator statScoreCalculator = spy(new StatScoreCalculator());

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
            statScoreCalculator,   // 실제 계산을 유지하고 종료 뒤 재계산 여부만 관찰한다.
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC), fixtureListedPlayerRepository);

    @ParameterizedTest
    @ValueSource(longs = {0L, 100L})
    @DisplayName("이중 정산 방지: 이미 정산된 선수·경기면 예외 없이 스킵하고 아무것도 저장하지 않는다 (§5)")
    void settleSkipsWhenAlreadySettled(long perShareAmount) {
        // 스케줄러 재시작·중복 트리거로 settle이 두 번 불리는 상황 재현.
        // UNIQUE(fixture_id, player_id)가 DB에서 최후 방어하지만(S8), 서비스는
        // 그 전에 exists 확인으로 조용히 스킵해야 한다 — 두 번째 호출이 예외로
        // 터지면 정상 재시도 경로까지 같이 죽는다.
        when(payoutRepository.existsByFixtureIdAndPlayerId(1L, 10L)).thenReturn(true);
        DividendPayout paid = payout(100L, 1_000L, perShareAmount, FIXED_NOW);
        when(payoutRepository.findByFixtureIdAndPlayerId(1L, 10L)).thenReturn(Optional.of(paid));
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(mock(Fixture.class)));

        assertDoesNotThrow(() -> service.settle(1L, 10L));
        assertTrue(service.isPlayerSettled(1L, 10L));

        verify(payoutRepository, never()).save(any());
        verify(payoutRepository, never()).saveAll(any());
        verify(fixtureRepository).findWithLockById(1L);
        verifyNoInteractions(playerRepository, entitlementRepository,
                walletRepository, accountTransactionService);
    }

    @Test
    @DisplayName("FT 스냅샷은 매도 주문에 잠긴 수량까지 현재 보유자의 권리로 저장한다")
    void snapshotsAvailableAndLockedSharesAtFullTime() {
        Player player = mock(Player.class);
        Fixture fixture = mock(Fixture.class);
        Holding holding = mock(Holding.class);
        Member member = mock(Member.class);
        when(player.getId()).thenReturn(10L);
        when(fixture.getId()).thenReturn(1L);
        when(fixture.getStatus()).thenReturn(FixtureStatus.FINISHED);
        when(playerRepository.findWithLockById(10L)).thenReturn(Optional.of(player));
        when(player.getDividendUnit()).thenReturn(100L);
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(1_000L);
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(matchStat(MatchSide.HOME, 90, 0, 0, 6_500, 0)));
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
        ArgumentCaptor<DividendPayout> payoutCaptor = ArgumentCaptor.forClass(DividendPayout.class);
        verify(payoutRepository).save(payoutCaptor.capture());
        DividendPayout provisional = payoutCaptor.getValue();
        assertEquals(1L, provisional.getFixtureId());
        assertEquals(10L, provisional.getPlayerId());
        assertEquals(1_000L, provisional.getStatScoreMilli());
        assertEquals(100L, provisional.getPerShareAmount());
        assertNull(provisional.getSettledAt());
        verifyNoInteractions(walletRepository, accountTransactionService);
    }

    @Test
    @DisplayName("반복 FT는 처음 저장한 보유량을 다시 계산하거나 덮어쓰지 않는다")
    void repeatedFullTimePreservesFirstEntitlementSnapshot() {
        DividendEntitlement existing = mock(DividendEntitlement.class);
        DividendPayout provisional = payout(100L, 1_000L, 100L, null);
        when(entitlementRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(List.of(existing));
        when(payoutRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(provisional));
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(mock(Fixture.class)));

        service.onFullTime(1L, 10L);

        verify(entitlementRepository, never()).saveAll(any());
        verifyNoInteractions(holdingRepository);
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
        when(payoutRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenAnswer(invocation -> savedPayoutList.stream().findFirst());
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

    @Test
    @DisplayName("임시 배당 행은 존재해도 settledAt이 없으면 지급 완료가 아니다")
    void provisionalPayoutIsNotSettled() {
        DividendPayout provisional = payout(100L, 1_000L, 100L, null);
        assertNull(provisional.getSettledAt());
        when(payoutRepository.existsByFixtureIdAndPlayerId(1L, 10L)).thenReturn(true);
        when(payoutRepository.findByFixtureIdAndPlayerId(1L, 10L)).thenReturn(Optional.of(provisional));

        assertFalse(service.isPlayerSettled(1L, 10L));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("정산은 임시 행 ID를 유지하며 최종 스탯과 지급 시각을 반영한다")
    void settlementUpdatesPendingPayoutWithSameId(boolean zeroDividend) {
        Member member = mock(Member.class);
        Wallet wallet = Wallet.createEmpty(20L);
        DividendEntitlement entitlement = mock(DividendEntitlement.class);
        givenSettlement(member, wallet, entitlement, MatchSide.HOME, 1_000L, 1_000L, 10L);
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(matchStat(MatchSide.HOME, zeroDividend ? 0 : 90,
                        0, 0, zeroDividend ? 6_500 : 6_600, 0)));
        // D=4,000, FT S=1,000 → 4,000. 최종 평점 6.6이면 S=1,200 → 4,800.
        DividendPayout provisional = payout(100L, 1_000L, 4_000L, null);
        AtomicReference<DividendPayout> persistedPayout = new AtomicReference<>(provisional);
        assertNull(provisional.getSettledAt());
        when(payoutRepository.existsByFixtureIdAndPlayerId(1L, 10L)).thenReturn(true);
        when(payoutRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenAnswer(invocation -> Optional.of(persistedPayout.get()));
        when(payoutRepository.save(any(DividendPayout.class))).thenAnswer(invocation -> {
            DividendPayout saved = invocation.getArgument(0);
            persistedPayout.set(saved);
            return saved;
        });

        var paidAmounts = service.settle(1L, 10L);

        assertEquals(zeroDividend ? java.util.Map.of() : java.util.Map.of(20L, 48_000L), paidAmounts);
        assertEquals(zeroDividend ? 0L : 48_000L, wallet.getBalance());
        DividendPayout finalized = persistedPayout.get();
        assertEquals(100L, finalized.getId());
        assertEquals(zeroDividend ? 0L : 1_200L, finalized.getStatScoreMilli());
        assertEquals(zeroDividend ? 0L : 4_800L, finalized.getPerShareAmount());
        assertEquals(FIXED_NOW, finalized.getSettledAt());
        if (zeroDividend) {
            verifyNoInteractions(accountTransactionService);
        } else {
            ArgumentCaptor<List<EntryLine>> lines = entryLineCaptor();
            verify(accountTransactionService).record(eq(100L), lines.capture());
            assertEquals(0L, lines.getValue().stream().mapToLong(EntryLine::cashDelta).sum());
        }
        verifyNoInteractions(holdingRepository);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("FT 스탯이나 난이도가 부족하면 임시 0원 기록을 만들지 않는다")
    void fullTimeDoesNotPersistFakeZeroForIncompleteInputs(boolean missingStat) {
        Fixture fixture = givenFullTimeInputs();
        if (missingStat) {
            when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L)).thenReturn(Optional.empty());
        } else {
            when(fixture.getHomeDifficultyWeightMilli()).thenReturn(null);
        }

        service.onFullTime(1L, 10L);

        verify(payoutRepository, never()).save(any());
        verify(payoutRepository, never()).saveAll(any());
        verifyNoInteractions(walletRepository, accountTransactionService);
    }

    @Test
    @DisplayName("FT 실제 결장 스탯의 0원은 미정산 임시 기록으로 남긴다")
    void fullTimePersistsKnownZeroAsProvisional() {
        givenFullTimeInputs();
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(matchStat(MatchSide.HOME, 0, 0, 0, 6_500, 0)));

        service.onFullTime(1L, 10L);

        ArgumentCaptor<DividendPayout> payoutCaptor = ArgumentCaptor.forClass(DividendPayout.class);
        verify(payoutRepository).save(payoutCaptor.capture());
        assertEquals(0L, payoutCaptor.getValue().getStatScoreMilli());
        assertEquals(0L, payoutCaptor.getValue().getPerShareAmount());
        assertNull(payoutCaptor.getValue().getSettledAt());
        verifyNoInteractions(walletRepository, accountTransactionService);
    }

    @ParameterizedTest
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLEMENT_CANCELED", "SETTLED"})
    @DisplayName("종료 이후 미리보기는 저장된 배당 결과와 상태를 읽고 다시 계산하지 않는다")
    void postFullTimePreviewUsesPersistedPayoutWithoutRecalculation(FixtureStatus status) {
        givenPreviewInputs(status);
        Instant settledAt = status == FixtureStatus.SETTLED ? FIXED_NOW : null;
        DividendPayout stored = payout(100L, 1_000L, 100L, settledAt);
        when(payoutRepository.findByFixtureId(1L)).thenReturn(List.of(stored));

        var preview = service.getFixtureDividends(1L).getFirst();

        assertEquals(1_000L, preview.statScoreMilli());
        assertEquals(100L, preview.perShareAmountUnit());
        assertEquals(status, preview.fixtureStatus());
        assertEquals(settledAt, preview.settledAt());
        verify(statScoreCalculator, never()).calculateMilli(any());
        verify(payoutRepository, never()).save(any());
        verifyNoInteractions(walletRepository, accountTransactionService, entitlementRepository);
    }

    @Test
    @DisplayName("종료 뒤 배당 행이 없으면 최신 스탯으로 재계산하거나 0원으로 대체하지 않는다")
    void postFullTimePreviewKeepsMissingPayoutUnknown() {
        givenPreviewInputs(FixtureStatus.FINISHED);
        when(payoutRepository.findByFixtureId(1L)).thenReturn(List.of());

        var preview = service.getFixtureDividends(1L).getFirst();

        assertNull(preview.statScoreMilli());
        assertNull(preview.perShareAmountUnit());
        assertNull(preview.settledAt());
        assertEquals(FixtureStatus.FINISHED, preview.fixtureStatus());
        verify(statScoreCalculator, never()).calculateMilli(any());
        verify(payoutRepository, never()).save(any());
    }

    private Fixture givenFullTimeInputs() {
        Player player = mock(Player.class);
        Fixture fixture = mock(Fixture.class);
        when(player.getId()).thenReturn(10L);
        when(fixture.getId()).thenReturn(1L);
        when(fixture.getStatus()).thenReturn(FixtureStatus.FINISHED);
        when(player.getDividendUnit()).thenReturn(100L);
        when(playerRepository.findWithLockById(10L)).thenReturn(Optional.of(player));
        when(fixtureRepository.findWithLockById(1L)).thenReturn(Optional.of(fixture));
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(1_000L);
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(1L, 10L))
                .thenReturn(Optional.of(matchStat(MatchSide.HOME, 90, 0, 0, 6_500, 0)));
        when(payoutRepository.save(any(DividendPayout.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        return fixture;
    }

    private void givenPreviewInputs(FixtureStatus status) {
        Fixture fixture = mock(Fixture.class);
        Player player = mock(Player.class);
        when(fixture.getStatus()).thenReturn(status);
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(1_000L);
        when(fixtureRepository.findById(1L)).thenReturn(Optional.of(fixture));
        when(player.getId()).thenReturn(10L);
        when(player.getName()).thenReturn("Player");
        when(player.getDividendUnit()).thenReturn(100L);
        when(fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(1L)).thenReturn(List.of(
                com.dfkef.footballstock.feed.domain.FixtureListedPlayer.builder()
                        .fixtureId(1L).playerId(10L).teamSide(MatchSide.HOME).externalTeamId(30L).build()));
        when(playerRepository.findAllById(List.of(10L))).thenReturn(List.of(player));
        // 저장된 배당과 일부러 다른 최신 스탯: 재계산하면 S=9,000, 주당 900이 된다.
        when(playerMatchStatRepository.findByFixtureIdAndPlayerIdIn(1L, List.of(10L)))
                .thenReturn(List.of(matchStat(MatchSide.HOME, 90, 1, 0, 6_500, 0)));
    }

    private DividendPayout payout(long id, long score, long amount, Instant settledAt) {
        DividendPayout payout = spy(DividendPayout.builder()
                .fixtureId(1L).playerId(10L).statScoreMilli(score)
                .perShareAmount(amount).settledAt(settledAt).build());
        // 영속화가 부여한 ID만 준비한다. 점수·금액·정산 상태는 실제 도메인 값을 유지한다.
        doReturn(id).when(payout).getId();
        return payout;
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
