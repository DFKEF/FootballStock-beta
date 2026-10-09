package com.dfkef.footballstock.user.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.service.PortfolioValuationService;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;

/** 표시 단위 경계와 보너스 자격·부족분·UTC 지급일 계약을 검증한다. DB 원자성은 통합 테스트가 담당한다. */
class WalletServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-23T09:00:00Z");
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final PortfolioValuationService valuation = mock(PortfolioValuationService.class);
    private final MarketConfigService config = mock(MarketConfigService.class);
    private final AccountTransactionRepository transactions = mock(AccountTransactionRepository.class);
    private final AccountTransactionService ledger = mock(AccountTransactionService.class);
    private final Member member = new Member("user@example.com", "hashed", "user", Role.USER, NOW);
    private final Wallet wallet = Wallet.createEmpty(1L);
    private final WalletService service = serviceAt(NOW, ZoneOffset.UTC);

    @ParameterizedTest
    @CsvSource({
            "0, 0, 0, 0",
            "999, 999, 0, 0",
            "1000, 1001, 1, 1",
            "1001, 1999, 1, 1",
            "123456789, 2500500, 123456, 2500",
            "100000000, 0, 100000, 0"
    })
    void getWalletConvertsUnitToPtFloor(long balanceUnit, long lockedBalanceUnit,
                                       long expectedBalancePt, long expectedLockedPt) {
        Wallet queriedWallet = mock(Wallet.class);
        when(queriedWallet.getBalance()).thenReturn(balanceUnit);
        when(queriedWallet.getLockedBalance()).thenReturn(lockedBalanceUnit);
        when(walletRepository.findById(1L)).thenReturn(Optional.of(queriedWallet));

        WalletResponse response = service.getWallet(1L);

        assertEquals(expectedBalancePt, response.balancePt());
        assertEquals(expectedLockedPt, response.lockedBalancePt());
        verify(walletRepository, never()).findWithLockByMemberId(anyLong());
    }

    @ParameterizedTest
    @CsvSource({"0, 20000000", "12000000, 8000000", "19999999, 1"})
    void paysOnlyExactAssetShortfall(long totalAssetUnit, long expectedBonusUnit) {
        givenEligibleMember(totalAssetUnit);
        when(config.getDailyBonusThresholdPt()).thenReturn(20_000L);
        when(valuation.totalAssetUnit(1L)).thenReturn(totalAssetUnit);
        long lockedUnit = Math.min(2_000_000L, totalAssetUnit);
        if (lockedUnit > 0L) {
            wallet.reserve(lockedUnit);
        }

        service.claimDailyBonus(1L);

        assertEquals(totalAssetUnit - lockedUnit + expectedBonusUnit, wallet.getBalance());
        assertEquals(lockedUnit, wallet.getLockedBalance());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<EntryLine>> captor = ArgumentCaptor.forClass(List.class);
        verify(ledger).record(isNull(), captor.capture());
        List<EntryLine> lines = captor.getValue();
        assertEquals(2, lines.size());
        assertTrue(lines.stream().allMatch(line -> line.reason() == TransactionReason.DAILY_BONUS
                && line.player() == null && line.shareDelta() == 0L));
        assertEquals(0L, lines.stream().mapToLong(EntryLine::cashDelta).sum());
        EntryLine bonusPool = lines.stream().filter(line -> line.accountType() == AccountType.BONUS_POOL)
                .findFirst().orElseThrow();
        assertNull(bonusPool.member());
        assertEquals(-expectedBonusUnit, bonusPool.cashDelta());
        EntryLine user = lines.stream().filter(line -> line.accountType() == AccountType.USER)
                .findFirst().orElseThrow();
        assertSame(member, user.member());
        assertEquals(expectedBonusUnit, user.cashDelta());
    }

    @ParameterizedTest
    @EnumSource(value = Role.class, names = {"BOT", "ADMIN"})
    void nonUserCannotClaimBonus(Role role) {
        givenEligibleMember(12_000_000L);
        when(members.findWithLockById(1L)).thenReturn(Optional.of(
                new Member("other@example.com", "hash", "other", role, NOW)));

        assertBonusRejected(service);
        assertEquals(12_000_000L, wallet.getBalance());
        verifyNoInteractions(transactions, valuation, config, ledger);
    }

    @Test
    void withdrawnUserCannotClaimBonus() {
        givenEligibleMember(12_000_000L);
        when(members.isWithdrawnWithLock(1L)).thenReturn(true);

        assertBonusRejected(service);
        assertEquals(12_000_000L, wallet.getBalance());
        verifyNoInteractions(transactions, valuation, config, ledger);
    }

    @ParameterizedTest
    @CsvSource({"20000000", "20000001"})
    void totalAssetsAtOrAboveThresholdCannotClaim(long totalAssetUnit) {
        givenEligibleMember(12_000_000L);
        when(config.getDailyBonusThresholdPt()).thenReturn(20_000L);
        when(valuation.totalAssetUnit(1L)).thenReturn(totalAssetUnit);

        assertBonusRejected(service);
        assertEquals(12_000_000L, wallet.getBalance());
        verifyNoInteractions(ledger);
    }

    @Test
    void lockedCashDoesNotMakeMemberEligible() {
        givenEligibleMember(20_000_000L);
        wallet.reserve(19_000_000L);
        when(config.getDailyBonusThresholdPt()).thenReturn(20_000L);
        when(valuation.totalAssetUnit(1L)).thenReturn(wallet.getBalance() + wallet.getLockedBalance());

        assertBonusRejected(service);
        assertEquals(1_000_000L, wallet.getBalance());
        assertEquals(19_000_000L, wallet.getLockedBalance());
        verifyNoInteractions(ledger);
    }

    @ParameterizedTest
    @CsvSource({
            "2026-07-23T23:59:59Z, 2026-07-23T00:00:00Z, 2026-07-24T00:00:00Z",
            "2026-07-24T00:00:00Z, 2026-07-24T00:00:00Z, 2026-07-25T00:00:00Z"
    })
    void duplicateBonusUsesUtcDayRegardlessOfClockZone(String instant, String from, String to) {
        givenEligibleMember(12_000_000L);
        Instant fromInclusive = Instant.parse(from);
        Instant toExclusive = Instant.parse(to);
        when(transactions.existsByMemberIdAndReasonAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                1L, TransactionReason.DAILY_BONUS, fromInclusive, toExclusive)).thenReturn(true);

        assertBonusRejected(serviceAt(Instant.parse(instant), ZoneId.of("Asia/Seoul")));

        verify(transactions).existsByMemberIdAndReasonAndCreatedAtGreaterThanEqualAndCreatedAtLessThan(
                1L, TransactionReason.DAILY_BONUS, fromInclusive, toExclusive);
        assertEquals(12_000_000L, wallet.getBalance());
        verifyNoInteractions(valuation, config, ledger);
    }

    @Test
    void missingWalletFailsBeforeMemberLookup() {
        BusinessException exception = assertThrows(BusinessException.class, () -> service.claimDailyBonus(1L));
        assertEquals(ErrorCode.MEMBER_NOT_FOUND, exception.getErrorCode());
        verifyNoInteractions(members, ledger);
    }

    private WalletService serviceAt(Instant instant, ZoneId zone) {
        return new WalletService(walletRepository, null, Clock.fixed(instant, zone),
                members, valuation, config, transactions, ledger);
    }

    private void givenEligibleMember(long balanceUnit) {
        if (balanceUnit > 0L) {
            wallet.deposit(balanceUnit);
        }
        when(walletRepository.findWithLockByMemberId(1L)).thenReturn(Optional.of(wallet));
        when(members.findWithLockById(1L)).thenReturn(Optional.of(member));
    }

    private void assertBonusRejected(WalletService bonusService) {
        BusinessException exception = assertThrows(BusinessException.class, () -> bonusService.claimDailyBonus(1L));
        assertEquals(ErrorCode.BONUS_NOT_ELIGIBLE, exception.getErrorCode());
    }
}
