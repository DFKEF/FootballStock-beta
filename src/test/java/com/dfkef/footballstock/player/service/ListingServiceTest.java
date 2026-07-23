package com.dfkef.footballstock.player.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/**
 * {@link ListingService} 스펙 테스트 (TDD RED).
 * <p>
 * 검증 규칙 (§3.2, FORMULAS §1·§2, D3/D11/D26):
 * <ul>
 *   <li>상장가 P₀ = 몸값(€M) × 100 pt</li>
 *   <li>E[S]₀는 요청의 두 시즌 ΣS*·팀 경기 수를 {@link Es0Calculator}로 계산해
 *       상장 시 1회 고정 (이후 절대 갱신 금지 — D3/D11)</li>
 *   <li>배당 단가 D = 상장가 × 0.2% ÷ E[S]₀ (unit 정밀도, 역시 1회 고정)</li>
 *   <li>Player INSERT: status=LISTED, botIntensity 기본값 HIGH(D10 — 상장 직후는
 *       실유동성이 얇다), listedAt은 주입된 Clock</li>
 * </ul>
 * 오라클: FORMULAS §1 워크드 예시(홀란드 €200M → 20,000pt, E[S]₀ 10 → D 4.0pt)와
 * §2.4 통분 예시(A=300,000·G₁=50·B=200,000·G₂=40 → 5,700).
 * <p>
 * <b>추가할 케이스 (현재 시그니처로 불가능 — 의존성 주입 후 작성):</b>
 * <ul>
 *   <li>거래 기록 검증 (SCENARIOS S1) — 현재 생성자에 {@code AccountTransactionService}가
 *       없다. 주입 후: SHARE_ISSUER → TREASURY 전량 발행(SHARE_ISSUE, cashDelta 전부 0),
 *       TREASURY → 시장조성 봇 30% 배정(IPO_ALLOC), LIQUIDITY_POOL → 시장조성 봇 운영
 *       현금(MM_FUNDING — 국고가 아니다, D44). 세 사건이 서로 다른 그룹이며 각 그룹
 *       Σ=0인지 mock verify</li>
 *   <li>발행량이 market_config에서 나오는지 — {@code MarketConfigService} 주입 후
 *       "10,000이 하드코딩이 아니라 설정 조회 결과"임을 verify</li>
 *   <li>스냅샷 누락 시 명시적 실패 (D41 — 1.0 추측 금지)는 ΣS* 환산을 조립하는
 *       상위 경로(LeagueStrengthSyncService·임포터) 몫 — 이 서비스는 환산 완료된
 *       ΣS*를 받으므로 여기서는 검증 불가</li>
 *   <li>D의 나눗셈이 나누어떨어지지 않을 때의 반올림 방향(내림/반올림) — 문서 미확정.
 *       확정 후 E[S]₀=5.7 케이스의 dividendUnit(20,000,000 ÷ 5.7 = 3,508.77… unit)을 단언</li>
 * </ul>
 */
@Disabled("3단계: 선수 상장 조립 서비스 구현 후 활성화")
class ListingServiceTest {

    private static final Instant NOW = Instant.parse("2026-07-23T09:00:00Z");

    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    // Es0Calculator는 구현 완료된 순수 계산기라 목이 아니라 실물을 쓴다 (TESTING-GUIDE §6)
    private final ListingService service =
            new ListingService(playerRepository, new Es0Calculator(), clock);

    /** 홀란드형 요청 — 두 시즌 모두 팀 38경기에 ΣS* 380.0 → E[S]₀ = 10.0 (정확히 떨어지는 오라클). */
    private static ListingRequest haalandRequest() {
        // E[S]₀ = 0.7×(380,000÷38) + 0.3×(380,000÷38) = 0.7×10,000 + 0.3×10,000 = 10,000 milli
        return new ListingRequest(
                "Erling Haaland", "Manchester City", "FW",
                200,            // 몸값 €200M
                380_000L, 38,   // 직전 시즌 ΣS*×1,000, 팀 경기 수
                380_000L, 38);  // 지지난 시즌
    }

    private Player captureSavedPlayer() {
        ArgumentCaptor<Player> captor = ArgumentCaptor.forClass(Player.class);
        verify(playerRepository).save(captor.capture());
        return captor.getValue();
    }

    /** save가 DB에서 ID가 채워진 엔티티를 돌려주는 상황을 흉내낸다 (반환 ID 언박싱 대비). */
    private void givenSaveReturnsPlayerWithId(long id) {
        Player persisted = mock(Player.class);
        when(persisted.getId()).thenReturn(id);
        when(playerRepository.save(any(Player.class))).thenReturn(persisted);
    }

    @Test
    @DisplayName("상장가: 몸값 €200M × 100 = 20,000pt (§3.2)")
    void listingPriceIsMarketValueTimes100() {
        // given
        givenSaveReturnsPlayerWithId(1L);

        // when
        service.listPlayer(haalandRequest());

        // then — 몸값 200€M × 100 = 20,000pt 상장가
        Player saved = captureSavedPlayer();
        assertEquals(20_000L, saved.getListingPrice());
        assertEquals(200, saved.getMarketValueEurM());
    }

    @Test
    @DisplayName("E[S]₀·D 동결값: E[S]₀=10.0, D = 20,000pt×0.2%÷10 = 4,000 unit (FORMULAS §1)")
    void es0AndDividendUnitAreFixedAtListing() {
        // given
        givenSaveReturnsPlayerWithId(1L);

        // when
        service.listPlayer(haalandRequest());

        // then
        Player saved = captureSavedPlayer();
        // ΣS* 380.0 ÷ 38경기 = 10.0/경기, 70:30 가중평균도 10.0 → milli로 10,000
        assertEquals(10_000L, saved.getEs0BaselineMilli());
        // D = 상장가 × 0.2% ÷ E[S]₀
        //   = 20,000pt = 20,000,000 unit → × 0.002 = 40,000 unit → ÷ 10.0 = 4,000 unit (= 4.0pt)
        assertEquals(4_000L, saved.getDividendUnit());
    }

    @Test
    @DisplayName("발행·상태 기본값: 10,000주, status=LISTED, botIntensity=HIGH, listedAt=주입 Clock")
    void issuanceAndDefaultsAreApplied() {
        // given
        givenSaveReturnsPlayerWithId(1L);

        // when
        service.listPlayer(haalandRequest());

        // then
        Player saved = captureSavedPlayer();
        assertEquals("Erling Haaland", saved.getName());
        assertEquals("Manchester City", saved.getTeam());
        // 발행량은 §3.5 market_config 초기값 10,000주 (설정 조회 연결은 위 javadoc의 추가 케이스)
        assertEquals(10_000L, saved.getTotalShares());
        assertEquals(PlayerStatus.LISTED, saved.getStatus());
        // D10: 상장 직후는 실유동성이 얇으므로 봇 강도 기본값은 HIGH
        assertEquals(BotIntensity.HIGH, saved.getBotIntensity());
        // §3.5/§6.4: Instant.now() 직접 호출 금지 — 주입된 Clock의 시각이어야 한다
        assertEquals(NOW, saved.getListedAt());
    }

    @Test
    @DisplayName("반환값: 저장된 선수의 ID를 돌려준다")
    void returnsGeneratedPlayerId() {
        // given — save가 ID 42가 채워진 엔티티를 돌려주는 상황
        givenSaveReturnsPlayerWithId(42L);

        // when · then
        assertEquals(42L, service.listPlayer(haalandRequest()));
    }

    @Test
    @DisplayName("E[S]₀ 통분 오라클: ΣS* 300.0/50경기 + 200.0/40경기 → 5.700 (FORMULAS §2.4)")
    void es0UsesWeightedTwoSeasonAverage() {
        // given — FORMULAS §2.4 워크드 예시: (70×300,000×40 + 30×200,000×50) ÷ (100×50×40)
        //        = (840,000,000 + 300,000,000) ÷ 200,000 = 5,700 milli → E[S]₀ = 5.700
        ListingRequest request = new ListingRequest(
                "Rayan Cherki", "Manchester City", "MF",
                100,            // 몸값 €100M → 상장가 10,000pt
                300_000L, 50,
                200_000L, 40);
        givenSaveReturnsPlayerWithId(2L);

        // when
        service.listPlayer(request);

        // then — dividendUnit은 나눗셈이 안 떨어져 반올림 방향 확정 전이라 단언하지 않는다 (javadoc)
        Player saved = captureSavedPlayer();
        assertEquals(10_000L, saved.getListingPrice());
        assertEquals(5_700L, saved.getEs0BaselineMilli());
    }

    @Test
    @DisplayName("봇 강도 변경: 없는 선수 ID는 PLAYER_NOT_FOUND (D10)")
    void changeBotIntensityMissingPlayerThrows() {
        // given
        when(playerRepository.findById(99L)).thenReturn(Optional.empty());
        when(playerRepository.findWithLockById(99L)).thenReturn(Optional.empty());

        // when · then
        BusinessException ex = assertThrows(BusinessException.class,
                () -> service.changeBotIntensity(99L, "OFF"));
        assertEquals(ErrorCode.PLAYER_NOT_FOUND, ex.getErrorCode());
    }
}
