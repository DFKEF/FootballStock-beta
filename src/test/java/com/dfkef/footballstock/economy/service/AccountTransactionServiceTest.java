package com.dfkef.footballstock.economy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.invocation.Invocation;

/**
 * {@link AccountTransactionService#record} — 3단계 거래 기록 창구의 TDD 명세.
 * <p>
 * 검증 대상은 record() javadoc의 불변식 5개다 (DOMAIN-MODEL-MAP §2 E, D24):
 * <ol>
 *   <li>groupId는 호출마다 서비스가 새로 발급 — {@code issuesOneGroupIdPerCall},
 *       {@code issuesFreshGroupIdEachCall}
 *   <li>Clock 1회 읽기 → 그룹 전체 행이 같은 createdAt — {@code readsClockOnceForWholeGroup}
 *   <li>그룹 내 refId 균일 — {@code stampsSameRefIdOnEveryRow},
 *       {@code allowsNullRefIdForOriginlessEvents}
 *   <li>INSERT 전에 Σcash=0·Σshare=0 검증, 위반 시 예외 — {@code rejectsUnbalancedCashSum},
 *       {@code rejectsUnbalancedShareSum}
 *   <li>reason은 행별 값 (TRADE·FEE 혼합) — {@code persistsEachLineAsItsOwnRow}
 * </ol>
 * AND 3조건(불변식 4의 통과 조건: 저장까지 가려면 Σcash=0 ∧ Σshare=0)은 n+1 규칙대로
 * "전부 만족 1개 + 하나씩만 깬 2개"로 검증한다.
 * <p>
 * 저장 방식(save 반복 vs saveAll 1회)은 스펙이 아니므로 강제하지 않는다 —
 * {@link #savedRows()}가 두 경로 모두에서 저장된 행을 수집한다.
 * <p>
 * <b>현재 시그니처로 못 쓴 케이스 (구현 확정 후 추가):</b>
 * <ul>
 *   <li>예외를 BusinessException으로 승격 — 지금 ErrorCode에는 이 위반에 맞는
 *       코드가 없어 IllegalArgumentException으로 명세했다. 코드를 추가하면
 *       두 rejects* 테스트의 예외 타입만 바꾸면 된다
 *   <li>빈 lines 거부 여부 — 문서에 규정이 없어 명세하지 않았다
 * </ul>
 */
class AccountTransactionServiceTest {

    @Test
    void readsTreasuryShareBalanceFromLedger() {
        AccountTransactionRepository.TreasuryShares row =
                mock(AccountTransactionRepository.TreasuryShares.class);
        when(row.getPlayerId()).thenReturn(42L);
        when(row.getShares()).thenReturn(7_000L);
        when(repository.findShareBalanceByAccountTypeAndPlayerIdIn(
                AccountType.TREASURY, List.of(42L))).thenReturn(List.of(row));

        assertEquals(Map.of(42L, 7_000L), service.getTreasuryShares(List.of(42L)));
    }

    private static final Instant FIXED_NOW = Instant.parse("2026-07-23T12:00:00Z");

    private final AccountTransactionRepository repository = mock(AccountTransactionRepository.class);
    private final Member buyerMember = mock(Member.class);
    private final Member sellerMember = mock(Member.class);
    private final Player player = mock(Player.class);
    private final AccountTransactionService service =
            new AccountTransactionService(repository, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

    /**
     * DOMAIN-MODEL-MAP §2 E의 워크드 예시 G-77 그대로 — 12,000pt 체결 한 건.
     * 손계산: −12,030,000 + 11,970,000 + 60,000 = 0 (Σcash),  +6 −6 +0 = 0 (Σshare).
     * 12,000pt = 12,000,000 unit, 수수료 0.25% = 30,000 unit씩 양측, 소각 합 60,000.
     */
    private List<EntryLine> balancedTradeLines() {
        return List.of(
                new EntryLine(TransactionReason.TRADE, AccountType.USER,
                        buyerMember, player, -12_030_000L, 6L),
                new EntryLine(TransactionReason.TRADE, AccountType.USER,
                        sellerMember, player, 11_970_000L, -6L),
                new EntryLine(TransactionReason.FEE, AccountType.FEE_SINK,
                        null, player, 60_000L, 0L));
    }

    @Test
    @DisplayName("불변식 1a: 반환된 groupId를 그룹의 모든 행이 공유한다")
    void issuesOneGroupIdPerCall() {
        String groupId = service.record(77L, balancedTradeLines());

        assertNotNull(groupId);
        assertTrue(!groupId.isBlank(), "groupId must not be blank");
        List<AccountTransaction> rows = savedRows();
        assertEquals(3, rows.size());
        for (AccountTransaction row : rows) {
            assertEquals(groupId, row.getGroupId());
        }
    }

    @Test
    @DisplayName("불변식 1b: 호출할 때마다 새 groupId — 호출자가 정하는 값이 아니다")
    void issuesFreshGroupIdEachCall() {
        String first = service.record(77L, balancedTradeLines());
        String second = service.record(78L, balancedTradeLines());

        // 같으면 서로 다른 사건이 한 영수증으로 합쳐져 GROUP BY 검산이 무너진다
        assertNotEquals(first, second);
    }

    @Test
    @DisplayName("불변식 2: Clock은 1회만 읽어 모든 행이 같은 createdAt을 공유한다")
    void readsClockOnceForWholeGroup() {
        // 호출할 때마다 다른 시각을 주는 시계를 꽂는다. 행마다 clock을 다시 읽는
        // 구현이면 createdAt이 t0/t1/t2로 갈라져 여기서 빨간불이 난다.
        Instant t0 = FIXED_NOW;
        Clock tickingClock = mock(Clock.class);
        when(tickingClock.instant()).thenReturn(t0, t0.plusMillis(1), t0.plusMillis(2), t0.plusMillis(3));
        AccountTransactionService tickingService = new AccountTransactionService(repository, tickingClock);

        tickingService.record(77L, balancedTradeLines());

        List<AccountTransaction> rows = savedRows();
        assertEquals(3, rows.size());
        for (AccountTransaction row : rows) {
            assertEquals(t0, row.getCreatedAt());
        }
    }

    @Test
    @DisplayName("불변식 3: 그룹의 모든 행에 같은 refId가 찍힌다")
    void stampsSameRefIdOnEveryRow() {
        service.record(77L, balancedTradeLines());

        List<AccountTransaction> rows = savedRows();
        assertEquals(3, rows.size());
        for (AccountTransaction row : rows) {
            assertEquals(77L, row.getRefId());
        }
    }

    @Test
    @DisplayName("불변식 3 보완: 원본 없는 사건(보너스 등)은 refId null 그대로 저장")
    void allowsNullRefIdForOriginlessEvents() {
        // S9의 충전 보너스 흐름: BONUS_POOL → USER, 20,000pt = 20,000,000 unit
        // 손계산: −20,000,000 + 20,000,000 = 0
        List<EntryLine> bonusLines = List.of(
                new EntryLine(TransactionReason.DAILY_BONUS, AccountType.BONUS_POOL, null, null, -20_000_000L, 0L),
                new EntryLine(TransactionReason.DAILY_BONUS, AccountType.USER,
                        buyerMember, null, 20_000_000L, 0L));

        service.record(null, bonusLines);

        List<AccountTransaction> rows = savedRows();
        assertEquals(2, rows.size());
        for (AccountTransaction row : rows) {
            assertNull(row.getRefId());
        }
    }

    @Test
    @DisplayName("불변식 5: reason·금액은 행별로 보존 — 한 그룹에 TRADE와 FEE가 섞인다")
    void persistsEachLineAsItsOwnRow() {
        service.record(77L, balancedTradeLines());

        List<AccountTransaction> rows = savedRows();
        assertEquals(3, rows.size());

        // 매수자 행: 체결대금 12,000,000 + 수수료 30,000 = 12,030,000 유출, +6주
        AccountTransaction buyer = rowWithCashDelta(rows, -12_030_000L);
        assertEquals(TransactionReason.TRADE, buyer.getReason());
        assertEquals(AccountType.USER, buyer.getAccountType());
        assertEquals(6L, buyer.getShareDelta());
        assertSame(buyerMember, buyer.getMember());
        assertSame(player, buyer.getPlayer());

        // 매도자 행: 체결대금 12,000,000 − 수수료 30,000 = 11,970,000 유입, −6주
        AccountTransaction seller = rowWithCashDelta(rows, 11_970_000L);
        assertEquals(TransactionReason.TRADE, seller.getReason());
        assertEquals(AccountType.USER, seller.getAccountType());
        assertEquals(-6L, seller.getShareDelta());
        assertSame(sellerMember, seller.getMember());
        assertSame(player, seller.getPlayer());

        // 소각 행: 양측 수수료 합 60,000 — 같은 그룹이어야 Σcash=0이 성립한다
        AccountTransaction fee = rowWithCashDelta(rows, 60_000L);
        assertEquals(TransactionReason.FEE, fee.getReason());
        assertEquals(AccountType.FEE_SINK, fee.getAccountType());
        assertEquals(0L, fee.getShareDelta());
        assertNull(fee.getMember());
        assertSame(player, fee.getPlayer());
    }

    @Test
    @DisplayName("불변식 4a: Σcash≠0이면 예외 — 저장은 한 행도 일어나지 않는다")
    void rejectsUnbalancedCashSum() {
        // 매도자 행만 1,000 unit 덜 받게 조작: Σcash = −1,000 (돈이 새는 버그 재현)
        // Σshare = +6 −6 = 0 — share 조건은 만족시켜 cash 위반만 단독으로 잡는다 (n+1)
        List<EntryLine> leakyLines = List.of(
                new EntryLine(TransactionReason.TRADE, AccountType.USER,
                        buyerMember, player, -12_030_000L, 6L),
                new EntryLine(TransactionReason.TRADE, AccountType.USER,
                        sellerMember, player, 11_969_000L, -6L),
                new EntryLine(TransactionReason.FEE, AccountType.FEE_SINK,
                        null, player, 60_000L, 0L));

        assertThrows(IllegalArgumentException.class, () -> service.record(77L, leakyLines));
        verifyNoInteractions(repository);   // "INSERT 전에 검증" — 부분 저장 금지
    }

    @Test
    @DisplayName("불변식 4b: Σshare≠0이면 예외 — 주식이 무에서 생기면 안 된다")
    void rejectsUnbalancedShareSum() {
        // 매도자 행이 5주만 내놓게 조작: Σshare = +6 −5 = +1 (주식 증발/복제 버그 재현)
        // Σcash = 0 — cash 조건은 만족시켜 share 위반만 단독으로 잡는다 (n+1)
        List<EntryLine> dupShareLines = List.of(
                new EntryLine(TransactionReason.TRADE, AccountType.USER,
                        buyerMember, player, -12_030_000L, 6L),
                new EntryLine(TransactionReason.TRADE, AccountType.USER,
                        sellerMember, player, 11_970_000L, -5L),
                new EntryLine(TransactionReason.FEE, AccountType.FEE_SINK,
                        null, player, 60_000L, 0L));

        assertThrows(IllegalArgumentException.class, () -> service.record(77L, dupShareLines));
        verifyNoInteractions(repository);
    }

    // ------------------------------------------------------------------
    // 헬퍼
    // ------------------------------------------------------------------

    /**
     * mock 리포지토리에 저장된 행 전부 — save() 반복이든 saveAll() 1회든 모두 수집한다.
     * 저장 "방식"은 스펙이 아니고, 저장된 "내용"만 스펙이기 때문이다.
     */
    @SuppressWarnings("unchecked")
    private List<AccountTransaction> savedRows() {
        List<AccountTransaction> rows = new ArrayList<>();
        for (Invocation invocation : mockingDetails(repository).getInvocations()) {
            String name = invocation.getMethod().getName();
            if (name.equals("save")) {
                rows.add((AccountTransaction) invocation.getArgument(0));
            } else if (name.equals("saveAll")) {
                for (AccountTransaction row : (Iterable<AccountTransaction>) invocation.getArgument(0)) {
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    /** 저장 순서를 스펙으로 만들지 않기 위해 행은 cashDelta로 찾는다. */
    private static AccountTransaction rowWithCashDelta(List<AccountTransaction> rows, long cashDelta) {
        return rows.stream()
                .filter(row -> row.getCashDelta() == cashDelta)
                .findFirst()
                .orElseThrow(() -> new AssertionError("no row with cashDelta=" + cashDelta));
    }
}
