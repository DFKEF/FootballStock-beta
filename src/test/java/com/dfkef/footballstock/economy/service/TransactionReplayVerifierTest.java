package com.dfkef.footballstock.economy.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link TransactionReplayVerifier#verify} — 재생 검사기의 스펙 (TDD RED, Week 2 첫 구현 대상).
 * <p>
 * 검증 규칙 (verify() javadoc §4.3·§6.3, DOMAIN-MODEL-MAP §2 E, D24):
 * <ul>
 *   <li>그룹별 Σcash=0·Σshare=0 재검증 — {@code detectsGroupWithBrokenCashSum},
 *       {@code detectsGroupWithBrokenShareSum} (n+1: 하나씩만 깬다)
 *   <li>음수 잔액 없음 (§6.3-3) — {@code detectsNegativeReplayedBalance}
 *   <li>통화량 지표: 시중 자금 = USER 현금 합 / 발행 = 풀 3종에서 나간 돈 누적 /
 *       소각 = FEE_SINK로 들어온 돈 누적 (§3.4, D24) — {@code computesCurrencyMetricsByReplay}
 * </ul>
 * <p>
 * <b>현재 시그니처로 못 쓴 케이스 (추가할 케이스, 의존성 주입 확정 후):</b>
 * <ul>
 *   <li>Wallet/Holding 실제 값과의 불일치 감지 — WalletRepository·HoldingRepository가
 *       아직 주입되지 않아(클래스 TODO) 현재 상태를 스텁으로 줄 방법이 없다.
 *       추가 시 대조식은 반드시 예약 포함 합계여야 한다:
 *       {@code balance + lockedBalance} / {@code quantity + lockedQuantity} (S7 —
 *       가용분만 대조하면 미체결 주문 하나로 오탐)
 *   <li>재생 결과와 현재 상태의 "일치" 판정 — 위와 같은 이유로 빈 기록 케이스만
 *       일치로 명세했다 (빈 기록 ↔ 빈 지갑은 어느 구현에서도 일치)
 *   <li>주식 총량 = SHARE_ISSUER에서 나간 주식 합(발행량) 대조 (§6.3-2)
 * </ul>
 * <b>스텁 전제:</b> 전체 조회를 {@code findAll()}로 스텁했다. 구현이 프로젝션·집계
 * 쿼리(§3.2 규칙 5)로 가면 리포지토리 메서드가 새로 생기므로 스텁도 같이 옮겨야 한다.
 * <b>픽스처 제약:</b> {@code AccountTransaction}은 공개 생성자·setter가 없어(append-only
 * 설계) 리플렉션으로 행을 만든다 — 필드명이 바뀌면 이 파일의 헬퍼도 같이 바꿔야 한다.
 */
@Disabled("3단계: 거래 기록 재생 검증 구현 후 활성화")
class TransactionReplayVerifierTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-07-23T12:00:00Z");

    private final AccountTransactionRepository repository = mock(AccountTransactionRepository.class);
    private final TransactionReplayVerifier verifier = new TransactionReplayVerifier(repository);

    private final Member m1 = member(1L);
    private final Player p1 = player(10L);

    @Test
    @DisplayName("기록이 하나도 없으면: 일치 판정, 지표는 전부 0")
    void emptyHistoryIsConsistent() {
        when(repository.findAll()).thenReturn(List.of());

        IntegrityReport report = verifier.verify();

        assertTrue(report.consistent());
        assertTrue(report.mismatches().isEmpty());
        assertEquals(0L, report.circulatingSupplyUnit());
        assertEquals(0L, report.totalIssuedUnit());
        assertEquals(0L, report.totalBurnedUnit());
    }

    @Test
    @DisplayName("통화량 지표: 시중 자금·누적 발행·누적 소각을 기록 재생으로 산출 (D24)")
    void computesCurrencyMetricsByReplay() {
        // 4개 사건, 전 그룹 Σcash=0·Σshare=0 (각 줄 손계산은 그룹 주석 참조)
        when(repository.findAll()).thenReturn(List.of(
                // G-ISSUE 상장 주식 발행: SHARE_ISSUER −10,000주 / TREASURY +10,000주 (Σshare=0)
                tx("G-ISSUE", AccountType.SHARE_ISSUER, null, p1, 0L, -10_000L, TransactionReason.SHARE_ISSUE, null),
                tx("G-ISSUE", AccountType.TREASURY, null, p1, 0L, 10_000L, TransactionReason.SHARE_ISSUE, null),
                // G-BONUS 충전 보너스: BONUS_POOL −20,000,000 / m1 +20,000,000 (Σcash=0)
                tx("G-BONUS", AccountType.BONUS_POOL, null, null, -20_000_000L, 0L, TransactionReason.DAILY_BONUS, null),
                tx("G-BONUS", AccountType.USER, m1, null, 20_000_000L, 0L, TransactionReason.DAILY_BONUS, null),
                // G-TRADE 국고가 m1에게 6주 매도 (12,000pt 체결, 수수료 0.25% 양측):
                //   Σcash = −12,030,000 + 11,970,000 + 60,000 = 0, Σshare = +6 −6 = 0
                tx("G-TRADE", AccountType.USER, m1, p1, -12_030_000L, 6L, TransactionReason.TRADE, 500L),
                tx("G-TRADE", AccountType.TREASURY, null, p1, 11_970_000L, -6L, TransactionReason.TRADE, 500L),
                tx("G-TRADE", AccountType.FEE_SINK, null, p1, 60_000L, 0L, TransactionReason.FEE, 500L),
                // G-DIV 배당: DIVIDEND_POOL −731,250 / m1 +731,250 (Σcash=0)
                tx("G-DIV", AccountType.DIVIDEND_POOL, null, p1, -731_250L, 0L, TransactionReason.DIVIDEND, 900L),
                tx("G-DIV", AccountType.USER, m1, p1, 731_250L, 0L, TransactionReason.DIVIDEND, 900L)));

        IntegrityReport report = verifier.verify();

        // 시중 자금 = USER 현금 합 = 20,000,000 − 12,030,000 + 731,250 = 8,701,250
        assertEquals(8_701_250L, report.circulatingSupplyUnit());
        // 누적 발행 = 풀에서 나간 돈 = BONUS_POOL 20,000,000 + DIVIDEND_POOL 731,250 = 20,731,250
        //            (TREASURY 유입은 발행이 아니라 격리 해제 반대 방향 — 포함 금지, D24)
        assertEquals(20_731_250L, report.totalIssuedUnit());
        // 누적 소각 = FEE_SINK로 들어온 돈 = 60,000
        assertEquals(60_000L, report.totalBurnedUnit());
        // consistent는 여기서 단언하지 않는다 — Wallet/Holding 대조가 스텁 불가(클래스 javadoc)
    }

    @Test
    @DisplayName("그룹 Σcash≠0 감지: 어느 그룹이 깨졌는지 groupId로 지목해야 한다")
    void detectsGroupWithBrokenCashSum() {
        // 상대 계좌 없이 돈이 생긴 버그 재현: G-BAD의 Σcash = +100,000 (Σshare = 0 유지 — n+1)
        when(repository.findAll()).thenReturn(List.of(
                tx("G-BAD", AccountType.USER, m1, null, 100_000L, 0L, TransactionReason.TRADE, 501L)));

        IntegrityReport report = verifier.verify();

        assertFalse(report.consistent());
        assertFalse(report.mismatches().isEmpty());
        // 전체 합 검사로는 사건을 못 찾는다 — 보고서가 깨진 그룹을 지목해야 수리가 가능
        assertTrue(report.mismatches().stream().anyMatch(m -> m.contains("G-BAD")),
                "mismatch should name the broken group G-BAD, got: " + report.mismatches());
    }

    @Test
    @DisplayName("그룹 Σshare≠0 감지: 주식이 무에서 생긴 그룹을 잡는다")
    void detectsGroupWithBrokenShareSum() {
        // Σcash = 0 유지, Σshare = +5 (n+1 — share 조건만 단독으로 깬다)
        when(repository.findAll()).thenReturn(List.of(
                tx("G-BAD-S", AccountType.USER, m1, p1, 0L, 5L, TransactionReason.TRADE, 502L)));

        IntegrityReport report = verifier.verify();

        assertFalse(report.consistent());
        assertTrue(report.mismatches().stream().anyMatch(m -> m.contains("G-BAD-S")),
                "mismatch should name the broken group G-BAD-S, got: " + report.mismatches());
    }

    @Test
    @DisplayName("음수 잔액 감지: 그룹 합이 0이어도 재생 잔액이 음수면 불합격 (§6.3-3)")
    void detectsNegativeReplayedBalance() {
        // 잔액 0에서 출금부터 일어난 기록: 그룹 Σcash = −5,000 + 5,000 = 0으로 합격이지만
        // m1의 재생 잔액이 −5,000 — 그룹 검산만으로는 못 잡는 별도 불변식이다
        Member m2 = member(2L);
        when(repository.findAll()).thenReturn(List.of(
                tx("G-NEG", AccountType.USER, m1, null, -5_000L, 0L, TransactionReason.TRADE, 503L),
                tx("G-NEG", AccountType.USER, m2, null, 5_000L, 0L, TransactionReason.TRADE, 503L)));

        IntegrityReport report = verifier.verify();

        assertFalse(report.consistent());
        assertFalse(report.mismatches().isEmpty());
    }

    // ------------------------------------------------------------------
    // 픽스처 헬퍼 — append-only 엔티티라 공개 생성자가 없어 리플렉션으로 만든다
    // ------------------------------------------------------------------

    private static AccountTransaction tx(String groupId, AccountType accountType, Member member, Player player,
                                         long cashDelta, long shareDelta, TransactionReason reason, Long refId) {
        AccountTransaction row = newInstance(AccountTransaction.class);
        setField(row, "groupId", groupId);
        setField(row, "accountType", accountType);
        setField(row, "member", member);
        setField(row, "player", player);
        setField(row, "cashDelta", cashDelta);
        setField(row, "shareDelta", shareDelta);
        setField(row, "reason", reason);
        setField(row, "refId", refId);
        setField(row, "createdAt", FIXED_NOW);
        return row;
    }

    private static Member member(long id) {
        Member member = new Member("m" + id + "@test.local", "hash", "m" + id, Role.USER, FIXED_NOW);
        setField(member, "id", id);
        return member;
    }

    private static Player player(long id) {
        Player player = newInstance(Player.class);
        setField(player, "id", id);
        return player;
    }

    private static <T> T newInstance(Class<T> type) {
        try {
            Constructor<T> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot instantiate fixture: " + type.getSimpleName(), e);
        }
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot set fixture field: " + name, e);
        }
    }
}
