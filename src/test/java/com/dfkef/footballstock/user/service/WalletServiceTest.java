package com.dfkef.footballstock.user.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link WalletService} 스펙 테스트 (TDD RED — 구현 전이므로 전부 빨간불이 정상).
 * <p>
 * 검증 규칙: 지갑 조회 시 내부 unit을 pt로 변환해 응답한다 (D22 — 1pt = 1,000 unit,
 * 변환은 {@code Money.unitToPtFloor}, 1pt 미만은 내림).
 * <p>
 * <b>추가할 케이스 (현재 시그니처로 불가능 — 의존성 주입 후 작성):</b>
 * <ul>
 *   <li>{@code claimDailyBonus} 전체 (D15/D25/D42, SCENARIOS S9) — 현재 생성자에
 *       {@code MemberRepository}·{@code AccountTransactionService}·시가 조회 의존성이
 *       없어 준비(given) 자체가 불가능하다:
 *       <ul>
 *         <li>role=BOT이면 자격 검사 이전에 거부 (D42)</li>
 *         <li>총자산 = (balance + lockedBalance) + Σ(quantity + lockedQuantity) × 최근 체결가
 *             — 예약분 포함 (예약으로 가난한 척 → 보너스 → 취소 악용 차단)</li>
 *         <li>총자산 20,000pt 이상이면 {@code BONUS_NOT_ELIGIBLE}</li>
 *         <li>하루 1회 — 같은 날 재요청 시 {@code BONUS_NOT_ELIGIBLE} (주입된 Clock 기준)</li>
 *         <li>충족 시 20,000pt까지 <b>부족분만</b> 충전 (예: 총자산 12,000pt → +8,000pt,
 *             +20,000pt가 아니다 — S9)</li>
 *         <li>지급은 잔액 직접 세팅이 아니라
 *             {@code AccountTransactionService.record(reason=DAILY_BONUS, BONUS_POOL → USER)}
 *             호출로 기록 (mock verify)</li>
 *       </ul>
 *   </li>
 *   <li>지갑이 없는 회원 ID 조회 — 실패 정책 미확정</li>
 * </ul>
 */
@Disabled("6단계: 사용자 지갑 조회와 일일 보너스 구현 후 활성화")
class WalletServiceTest {

    /** 시간 규칙(§6.4/§3.5): 테스트는 항상 고정 시계를 주입한다. */
    private static final Instant NOW = Instant.parse("2026-07-23T09:00:00Z");

    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final WalletService service = new WalletService(walletRepository, clock);

    /**
     * Wallet은 보호 생성자만 있어(엔티티 규칙 §3.3) 테스트에서는 getter를 스텁한 목으로 만든다.
     * 조회 경로가 락 유무 중 무엇을 쓰든 같은 지갑이 나오도록 둘 다 스텁한다.
     */
    private void givenWallet(long memberId, long balanceUnit, long lockedBalanceUnit) {
        Wallet wallet = mock(Wallet.class);
        when(wallet.getBalance()).thenReturn(balanceUnit);
        when(wallet.getLockedBalance()).thenReturn(lockedBalanceUnit);
        when(walletRepository.findById(memberId)).thenReturn(Optional.of(wallet));
        when(walletRepository.findWithLockByMemberId(memberId)).thenReturn(Optional.of(wallet));
    }

    @Test
    @DisplayName("잔액 조회: 내부 unit을 pt로 내림 변환해 응답한다 (D22)")
    void getWalletConvertsUnitToPtFloor() {
        // given — 잔액 123,456,789 unit, 예약액 2,500,500 unit
        givenWallet(1L, 123_456_789L, 2_500_500L);

        // when
        WalletResponse response = service.getWallet(1L);

        // then
        // 123,456,789 unit ÷ 1,000 = 123,456.789 → 내림 123,456 pt
        assertEquals(123_456L, response.balancePt());
        // 2,500,500 unit ÷ 1,000 = 2,500.5 → 내림 2,500 pt
        assertEquals(2_500L, response.lockedBalancePt());
    }

    @Test
    @DisplayName("시드머니 정합: 100,000pt = 100,000,000 unit이 정확히 100,000pt로 표시된다 (§3.1)")
    void seedMoneyRoundTrips() {
        // given — 가입 직후 시드머니 100,000pt = 100,000 × 1,000 = 100,000,000 unit
        givenWallet(2L, 100_000_000L, 0L);

        // when
        WalletResponse response = service.getWallet(2L);

        // then — unit ↔ pt 왕복에서 값이 변하면 안 된다
        assertEquals(100_000L, response.balancePt());
        assertEquals(0L, response.lockedBalancePt());
    }

    @Test
    @DisplayName("1pt 미만 잔액: 999 unit은 0pt — 반올림이 아니라 내림이다")
    void subPtBalanceFloorsToZero() {
        // given — 배당 잔차 등으로 1pt 미만 unit만 남은 지갑
        givenWallet(3L, 999L, 999L);

        // when
        WalletResponse response = service.getWallet(3L);

        // then — 999 ÷ 1,000 = 0.999 → 내림 0. 반올림(1pt)로 표시하면 없는 돈을 보여주는 것
        assertEquals(0L, response.balancePt());
        assertEquals(0L, response.lockedBalancePt());
    }
}
