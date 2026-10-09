package com.dfkef.footballstock.economy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.DividendEntitlement;
import com.dfkef.footballstock.economy.domain.DividendPayout;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * FT 보유량 기록과 최종 지급의 수량·중복 방지를 실제 {@link DividendService}로 검증한다.
 * <p>
 * 저장소는 상태를 들고 있는 가짜로 둔다. 한 번 저장한 보유량·지급 기록을 다음 호출이 그대로 보므로,
 * "한 번만 지급"은 테스트가 미리 정한 값이 아니라 서비스의 실제 중복 방지로 확인된다.
 */
class DividendPayoutFlowTest {

    private static final long FIXTURE_ID = 1L;
    private static final long PLAYER_ID = 10L;
    private static final long MEMBER_ID = 20L;
    private static final long DIVIDEND_UNIT = 100L;
    private static final long DIFFICULTY_WEIGHT_MILLI = 1_000L;
    private static final Instant SETTLED_AT = Instant.parse("2026-08-11T21:00:00Z");

    private final List<DividendEntitlement> savedEntitlementList = new ArrayList<>();
    private final List<DividendPayout> savedPayoutList = new ArrayList<>();
    private final List<List<EntryLine>> recordedLineGroupList = new ArrayList<>();
    private final Wallet wallet = Wallet.createEmpty(MEMBER_ID);

    private List<Holding> currentHoldingList = List.of();
    private PlayerMatchStat currentStat;
    private DividendService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        PlayerRepository playerRepository = mock(PlayerRepository.class);
        FixtureRepository fixtureRepository = mock(FixtureRepository.class);
        PlayerMatchStatRepository playerMatchStatRepository = mock(PlayerMatchStatRepository.class);
        HoldingRepository holdingRepository = mock(HoldingRepository.class);
        MemberRepository memberRepository = mock(MemberRepository.class);
        WalletRepository walletRepository = mock(WalletRepository.class);
        DividendEntitlementRepository entitlementRepository = mock(DividendEntitlementRepository.class);
        DividendPayoutRepository payoutRepository = mock(DividendPayoutRepository.class);
        AccountTransactionService accountTransactionService = mock(AccountTransactionService.class);

        Player player = mock(Player.class);
        Fixture fixture = mock(Fixture.class);
        Member member = mock(Member.class);
        when(player.getDividendUnit()).thenReturn(DIVIDEND_UNIT);
        when(fixture.getHomeDifficultyWeightMilli()).thenReturn(DIFFICULTY_WEIGHT_MILLI);
        when(fixture.getAwayDifficultyWeightMilli()).thenReturn(DIFFICULTY_WEIGHT_MILLI);
        when(member.getId()).thenReturn(MEMBER_ID);

        when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));
        when(fixtureRepository.findById(FIXTURE_ID)).thenReturn(Optional.of(fixture));
        when(fixtureRepository.findWithLockById(FIXTURE_ID)).thenReturn(Optional.of(fixture));
        when(memberRepository.getReferenceById(MEMBER_ID)).thenReturn(member);
        when(walletRepository.findWithLockByMemberId(MEMBER_ID)).thenReturn(Optional.of(wallet));

        // 지금 보유량과 지금 저장된 스탯은 테스트 흐름이 바꾸는 대로 읽힌다.
        when(holdingRepository.findHoldersForDividendSnapshot(PLAYER_ID))
                .thenAnswer(invocation -> currentHoldingList);
        when(playerMatchStatRepository.findByFixtureIdAndPlayerId(FIXTURE_ID, PLAYER_ID))
                .thenAnswer(invocation -> Optional.ofNullable(currentStat));

        // 저장한 보유량·지급 기록·거래 기록을 기억해 다음 호출이 그대로 본다.
        when(entitlementRepository.saveAll(any())).thenAnswer(invocation -> {
            List<DividendEntitlement> entitlementList = invocation.getArgument(0);
            savedEntitlementList.addAll(entitlementList);
            return entitlementList;
        });
        when(entitlementRepository.findByFixtureIdAndPlayerId(FIXTURE_ID, PLAYER_ID))
                .thenAnswer(invocation -> List.copyOf(savedEntitlementList));
        when(payoutRepository.existsByFixtureIdAndPlayerId(FIXTURE_ID, PLAYER_ID))
                .thenAnswer(invocation -> !savedPayoutList.isEmpty());
        when(payoutRepository.save(any(DividendPayout.class))).thenAnswer(invocation -> {
            DividendPayout payout = invocation.getArgument(0);
            savedPayoutList.add(payout);
            return payout;
        });
        when(accountTransactionService.record(any(), any())).thenAnswer(invocation -> {
            recordedLineGroupList.add(List.copyOf((List<EntryLine>) invocation.getArgument(1)));
            return "dividend-group";
        });

        service = new DividendService(
                playerRepository,
                fixtureRepository,
                playerMatchStatRepository,
                holdingRepository,
                memberRepository,
                walletRepository,
                entitlementRepository,
                payoutRepository,
                accountTransactionService,
                new StatScoreCalculator(),
                Clock.fixed(SETTLED_AT, ZoneOffset.UTC),
                mock(com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository.class)
        );
    }

    @Test
    @DisplayName("FT의 가용 7주·잠금 3주를 고정하고 현재 3주여도 최종 주당 120으로 한 번 지급한다")
    void paysFinalDividendOnceFromFullTimeQuantity() {
        // Given: FT 시점 10주 보유, FT 스탯은 90분·평점 6.5 (임시 주당 배당 100)
        Holding fullTimeHolding = holding(10L);
        fullTimeHolding.reserve(3L);
        currentHoldingList = List.of(fullTimeHolding);
        currentStat = stat(6_500);

        // When: 경기 종료 처리
        service.onFullTime(FIXTURE_ID, PLAYER_ID);

        // Then: FT 보유량 10주만 적고, 지갑·지급 기록·거래 기록은 건드리지 않는다.
        assertEquals(List.of(10L), savedEntitlementList.stream().map(DividendEntitlement::getQuantityAtFt).toList());
        assertEquals(0L, wallet.getBalance());
        assertTrue(savedPayoutList.isEmpty());
        assertTrue(recordedLineGroupList.isEmpty());

        // Given: FT 뒤 7주를 팔아 3주만 남았고, 하루 뒤 최종 자료로 평점이 6.6으로 정정됐다.
        currentHoldingList = List.of(holding(3L));
        currentStat = stat(6_600);
        service.onFullTime(FIXTURE_ID, PLAYER_ID);
        assertEquals(1, savedEntitlementList.size());
        assertEquals(10L, savedEntitlementList.getFirst().getQuantityAtFt());

        // When: 최종 정산이 두 번 돈다 (재시도·중복 실행).
        service.settle(FIXTURE_ID, PLAYER_ID);
        service.settle(FIXTURE_ID, PLAYER_ID);

        /*
            Then: 손으로 계산한 값과 비교한다.
                  S = 출전 1,000 + (6,600 − 6,500) × 2 = 1,200, w = 1,000 → 주당 1,200 × 100 ÷ 1,000 = 120
                  지급 = FT 10주 × 120 = 1,200 (지금 남은 3주가 아니다), 한 번만
         */
        assertEquals(1_200L, wallet.getBalance());
        assertEquals(1, savedPayoutList.size());
        assertEquals(1_200L, savedPayoutList.getFirst().getStatScoreMilli());
        assertEquals(120L, savedPayoutList.getFirst().getPerShareAmount());
        assertEquals(1, recordedLineGroupList.size());

        List<EntryLine> lineList = recordedLineGroupList.getFirst();
        assertEquals(1_200L, cashDeltaOf(lineList, AccountType.USER));
        assertEquals(-1_200L, cashDeltaOf(lineList, AccountType.DIVIDEND_POOL));
    }

    private Holding holding(long quantity) {
        Holding holding = Holding.createEmpty(MEMBER_ID, PLAYER_ID);
        holding.addBought(quantity, 0L);
        return holding;
    }

    private PlayerMatchStat stat(int ratingMilli) {
        return PlayerMatchStat.builder()
                .fixtureId(FIXTURE_ID)
                .playerId(PLAYER_ID)
                .minutes(90)
                .goals(0)
                .assists(0)
                .ratingMilli(ratingMilli)
                .redCards(0)
                .teamSide(MatchSide.HOME)
                .build();
    }

    private long cashDeltaOf(List<EntryLine> lineList, AccountType accountType) {
        return lineList.stream()
                .filter(line -> line.accountType() == accountType)
                .mapToLong(EntryLine::cashDelta)
                .sum();
    }
}
