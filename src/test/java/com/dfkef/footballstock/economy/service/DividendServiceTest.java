package com.dfkef.footballstock.economy.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link DividendService} — 5단계 배당 스냅샷·정산의 TDD 명세.
 * <p>
 * 구현에 필요한 저장소와 원장 기록 서비스는 생성자에 준비되어 있다. 아래 핵심 규칙은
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
@Disabled("5단계: 경기 배당 정산 구현 후 활성화")
class DividendServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-07-23T12:00:00Z");

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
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
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

    @Test
    @Disabled("정상 배당 정산의 상태·거래 기록 테스트를 작성한 뒤 함께 활성화")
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
    }

    @Test
    @Disabled("정상 배당 정산 경로를 관찰할 수 있어야 no-op 구현을 배제할 수 있음")
    @DisplayName("멱등 확인이 첫 단계: 스킵 경로에서는 선수 조회도 스냅샷 접근도 없어야 한다")
    void settleChecksIdempotencyBeforeTouchingAnythingElse() {
        // settle javadoc의 순서 ①이 exists 확인이다. 스킵인데 선수 락(FOR UPDATE)이나
        // 스냅샷 조회부터 잡는 구현은 불필요한 락 경합을 만든다.
        when(payoutRepository.existsByFixtureIdAndPlayerId(1L, 10L)).thenReturn(true);

        assertDoesNotThrow(() -> service.settle(1L, 10L));

        verifyNoInteractions(playerRepository, entitlementRepository);
    }
}
