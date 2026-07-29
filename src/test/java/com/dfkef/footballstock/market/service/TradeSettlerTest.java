package com.dfkef.footballstock.market.service;

import org.junit.jupiter.api.Disabled;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

/**
 * {@link TradeSettler} — 체결 1건 정산 (§6.1 잠금 순서, §4.3 거래 기록, D22 수수료, DOMAIN-MODEL-MAP §2 D Holding.totalCost).
 * <p>
 * <b>픽스처 제약:</b> {@code Wallet}·{@code Holding}·{@code Order}는 protected 기본
 * 생성자만 있고 상태 변경 메서드·세터가 아직 없다(DOMAIN-MODEL-MAP §3.3 —
 * {@code wallet.lockForBuy(...)} 같은 의도 드러나는 메서드를 구현 시 추가할 예정).
 * 따라서 이 파일에서는 <b>정산 결과 상태(잔액·보유량 증감)를 단언할 수 없고</b>,
 * 지금 표현 가능한 것은 리포지토리 잠금 순서(상호작용)뿐이다. 아래 공백 목록의
 * 손계산 값들은 엔티티에 상태 변경 메서드가 생기는 즉시 실체 픽스처 기반
 * 상태 단언 테스트로 승격할 것.
 *
 * <h2>엔티티 메서드·의존성 확정 후 추가할 케이스 (손계산 오라클 포함)</h2>
 * 공통 예시: 매수 지정가 5,030pt 10주 vs maker 매도 5,000pt → 체결가 5,000pt(maker), 수량 10주,
 * 양쪽 수수료율 스냅샷 25bp(0.25%, D22 — 반드시 주문의 feeRateSnapshotBp를 쓸 것).
 * <ol>
 *   <li><b>매수자 정산 — 예약 해제·차감·초과 예약 반환:</b>
 *       접수 때 예약액(주문 가격 기준) = 5,030pt × 10주 × 1.0025
 *       = 50,300,000 unit × 1.0025 = 50,425,750 unit.
 *       실제 차감(maker 가격 기준) = 체결대금 5,000×10×1,000 = 50,000,000 unit
 *       + 수수료 ceil(50,000,000 × 25 / 10,000) = 125,000 unit → 합 50,125,000 unit.
 *       따라서 lockedBalance −50,425,750, balance +300,750(차액 환불) —
 *       즉 유리하게 체결된 초과 예약분 300,750 unit이 가용 잔액으로 돌아와야 한다.</li>
 *   <li><b>매도자 정산:</b> lockedQuantity −10, quantity −10(예약 해제 후 주식 감소),
 *       balance += 50,000,000 − 125,000 = +49,875,000 unit (대금 − 자기 몫 수수료).</li>
 *   <li><b>수수료 올림(D22):</b> 대금이 10,001pt(=10,001,000 unit)이면
 *       10,001,000 × 25 / 10,000 = 25,002.5 → 올림 25,003 unit. 내림·반올림이면 빨간불.</li>
 *   <li><b>매수자 Holding.totalCost 평균원가법 — 매수:</b> totalCost += 체결금액.
 *       위 예시면 += 50,000,000 unit. quantity += 10.</li>
 *   <li><b>매도자 Holding.totalCost 평균원가법 — 매도:</b>
 *       totalCost −= totalCost × 매도수량 ÷ 매도 전 quantity.
 *       예: 매도 전 quantity 20주·totalCost 100,000,000 unit에서 5주 매도 →
 *       −= 100,000,000 × 5 ÷ 20 = 25,000,000 → 75,000,000 unit 남음.</li>
 *   <li><b>거래 기록 호출 (AccountTransactionService — 아직 미주입, 프로덕션 TODO):</b>
 *       주입 후 {@code verify(accountTransactionService).record(tradeId, lines)}로
 *       한 그룹에 TRADE 행 2개 + FEE 행 3개(매수자·매도자·FEE_SINK)가 담기고
 *       cashDelta 합 0·shareDelta 합 0인지 검증 (SCENARIOS S3 표 그대로:
 *       매수자 −50,000,000/+10주, 매도자 +50,000,000/−10주,
 *       매수자 FEE −125,000, 매도자 FEE −125,000, FEE_SINK +250,000).</li>
 *   <li><b>매수자 Holding이 없으면 새로 만든다:</b> 첫 매수 회원은 holding 행이 없다 —
 *       findWithLock이 빈 값을 돌려줘도 정산이 실패하면 안 된다.</li>
 * </ol>
 */
@Disabled("4단계: 체결 정산과 잠금 순서 구현 후 활성화")
class TradeSettlerTest {

    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final TradeSettler settler = new TradeSettler(walletRepository, holdingRepository);

    private static final long PLAYER_ID = 1L;

    /** 회원 id·역할(BUY/SELL)에 맞는 주문 mock을 만든다. 지갑·보유 잠금 조회도 함께 스텁한다. */
    private Order orderOf(long memberId, OrderSide side, long price) {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(memberId);
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);

        Order order = mock(Order.class);
        when(order.getMember()).thenReturn(member);
        when(order.getPlayer()).thenReturn(player);
        when(order.getSide()).thenReturn(side);
        when(order.getPrice()).thenReturn(price);
        when(order.getQuantity()).thenReturn(10L);
        when(order.getRemainingQuantity()).thenReturn(10L);
        when(order.getFeeRateSnapshotBp()).thenReturn(25);   // §3.5 초기값 0.25%

        Wallet wallet = mock(Wallet.class);
        when(wallet.getBalance()).thenReturn(100_000_000L);        // 100,000pt — 넉넉히
        when(wallet.getLockedBalance()).thenReturn(100_000_000L);
        when(walletRepository.findWithLockByMemberId(memberId)).thenReturn(Optional.of(wallet));

        Holding holding = mock(Holding.class);
        when(holding.getQuantity()).thenReturn(100L);
        when(holding.getLockedQuantity()).thenReturn(100L);
        when(holdingRepository.findWithLockByMemberIdAndPlayerId(memberId, PLAYER_ID))
                .thenReturn(Optional.of(holding));
        return order;
    }

    @Test
    @DisplayName("잠금 순서 §6.1: 매도자 id(3) < 매수자 id(5)면 지갑·보유 모두 3번부터 잠근다")
    void locksAscendingWhenSellerIdIsSmaller() {
        // given — member_id 오름차순은 매수/매도 역할과 무관하다. 여기서는 매도자가 더 작은 id.
        Order buyOrder = orderOf(5L, OrderSide.BUY, 5_030L);
        Order sellOrder = orderOf(3L, OrderSide.SELL, 5_000L);

        // when — 체결가는 maker(매도) 가격 5,000pt (§4.2)
        settler.settle(buyOrder, sellOrder, 5_000L, 10L);

        // then — 데드락 방지: 두 지갑을 잠글 때 반드시 member_id 오름차순 (3 → 5)
        InOrder wallets = inOrder(walletRepository);
        wallets.verify(walletRepository).findWithLockByMemberId(3L);
        wallets.verify(walletRepository).findWithLockByMemberId(5L);

        // 보유 잠금도 같은 규칙 (§6.2 "상대방 wallet/holding 잠금(member_id 오름차순)")
        InOrder holdings = inOrder(holdingRepository);
        holdings.verify(holdingRepository).findWithLockByMemberIdAndPlayerId(3L, PLAYER_ID);
        holdings.verify(holdingRepository).findWithLockByMemberIdAndPlayerId(5L, PLAYER_ID);
    }

    @Test
    @DisplayName("잠금 순서 §6.1: 매수자 id(2) < 매도자 id(9)면 2번부터 — 역할이 아니라 id가 기준")
    void locksAscendingWhenBuyerIdIsSmaller() {
        // given — 반대 방향 케이스: 매수자가 더 작은 id. "항상 매도자 먼저" 같은
        // 역할 기반 구현이면 위 테스트와 이 테스트 중 하나만 통과하게 된다.
        Order buyOrder = orderOf(2L, OrderSide.BUY, 5_030L);
        Order sellOrder = orderOf(9L, OrderSide.SELL, 5_000L);

        // when
        settler.settle(buyOrder, sellOrder, 5_000L, 10L);

        // then
        InOrder wallets = inOrder(walletRepository);
        wallets.verify(walletRepository).findWithLockByMemberId(2L);
        wallets.verify(walletRepository).findWithLockByMemberId(9L);

        InOrder holdings = inOrder(holdingRepository);
        holdings.verify(holdingRepository).findWithLockByMemberIdAndPlayerId(2L, PLAYER_ID);
        holdings.verify(holdingRepository).findWithLockByMemberIdAndPlayerId(9L, PLAYER_ID);
    }
}
