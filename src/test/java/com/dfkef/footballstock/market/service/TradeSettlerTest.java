package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.repository.MarketMakerStateRepository;
import com.dfkef.footballstock.bot.repository.ValueTradingCycleRepository;
import com.dfkef.footballstock.bot.repository.ValueTradingCycleOrderRepository;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import com.dfkef.footballstock.economy.dto.EntryLine;
import java.util.Optional;
import java.lang.reflect.Constructor;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

/**
 * {@link TradeSettler} — 체결 1건 정산 (§6.1 잠금 순서, §4.3 거래 기록, D22 수수료, DOMAIN-MODEL-MAP §2 D Holding.totalCost).
 * <p>
 * <h2>체결 정산 케이스 (손계산 오라클 포함)</h2>
 * 공통 예시: 매수 지정가 5,030pt 10주 vs maker 매도 5,000pt → 체결가 5,000pt(maker), 수량 10주,
 * 양쪽 수수료율 스냅샷 25bp(0.25%, D22 — 반드시 주문의 feeRateSnapshotBp를 쓸 것).
 * <ol>
 *   <li><b>매수자 정산 — 예약금에서 실제 지출 소모·초과 예약액 반환:</b>
 *       접수 때 예약액(주문 가격 기준) = 5,030pt × 10주 × 1.0025
 *       = 50,300,000 unit × 1.0025 = 50,425,750 unit.
 *       실제 차감(maker 가격 기준) = 체결대금 5,000×10×1,000 = 50,000,000 unit
 *       + 수수료 ceil(50,000,000 × 25 / 10,000) = 125,000 unit → 합 50,125,000 unit.
 *       따라서 lockedBalance −50,425,750, balance +300,750(차액 환불) —
 *       즉 유리하게 체결된 초과 예약분 300,750 unit이 가용 잔액으로 돌아와야 한다.</li>
 *   <li><b>매도자 정산:</b> {@code lockedQuantity −10}. 예약된 10주를 체결분으로
 *       직접 소모하므로 가용 {@code quantity}는 정산 시 추가로 바뀌지 않는다.
 *       주문 접수 전 총보유량 기준으로는 10주 감소한다. 잔액은
 *       {@code 50,000,000 − 125,000 = +49,875,000 unit} 증가한다
 *       (대금 − 자기 몫 수수료).</li>
 *   <li><b>수수료 올림(D22):</b> 대금이 10,001pt(=10,001,000 unit)이면
 *       10,001,000 × 25 / 10,000 = 25,002.5 → 올림 25,003 unit. 내림·반올림이면 빨간불.</li>
 *   <li><b>매수자 Holding.totalCost 평균원가법 — 매수:</b> totalCost += 체결금액.
 *       위 예시면 += 50,000,000 unit. quantity += 10.</li>
 *   <li><b>매도자 Holding.totalCost 평균원가법 — 매도:</b>
 *       totalCost −= totalCost × 매도수량 ÷ 매도 전 quantity.
 *       예: 매도 전 quantity 20주·totalCost 100,000,000 unit에서 5주 매도 →
 *       −= 100,000,000 × 5 ÷ 20 = 25,000,000 → 75,000,000 unit 남음.</li>
 *   <li><b>거래 기록 호출 ({@code AccountTransactionService}):</b>
 *       주입 후 {@code verify(accountTransactionService).record(tradeId, lines)}로
 *       한 그룹에 TRADE 행 2개 + FEE 행 3개(매수자·매도자·FEE_SINK)가 담기고
 *       cashDelta 합 0·shareDelta 합 0인지 검증 (SCENARIOS S3 표 그대로:
 *       매수자 −50,000,000/+10주, 매도자 +50,000,000/−10주,
 *       매수자 FEE −125,000, 매도자 FEE −125,000, FEE_SINK +250,000).</li>
 *   <li><b>매수자 Holding이 없으면 새로 만든다:</b> 첫 매수 회원은 holding 행이 없다 —
 *       findWithLock이 빈 값을 돌려줘도 정산이 실패하면 안 된다.</li>
 * </ol>
 */
class TradeSettlerTest {

    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final AccountTransactionService accountTransactionService = mock(AccountTransactionService.class);
    private final TradeSettler settler =
            new TradeSettler(walletRepository, holdingRepository, accountTransactionService,
                    mock(MarketMakerStateRepository.class), mock(ValueTradingCycleRepository.class),
                    mock(ValueTradingCycleOrderRepository.class));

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
        settler.settle(tradeOf(1L), buyOrder, sellOrder, 5_000L, 10L);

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
        settler.settle(tradeOf(1L), buyOrder, sellOrder, 5_000L, 10L);

        // then
        InOrder wallets = inOrder(walletRepository);
        wallets.verify(walletRepository).findWithLockByMemberId(2L);
        wallets.verify(walletRepository).findWithLockByMemberId(9L);

        InOrder holdings = inOrder(holdingRepository);
        holdings.verify(holdingRepository).findWithLockByMemberIdAndPlayerId(2L, PLAYER_ID);
        holdings.verify(holdingRepository).findWithLockByMemberIdAndPlayerId(9L, PLAYER_ID);
    }

    @Test
    @DisplayName("가격 개선 환불: 대금 차액과 매수 수수료 차액을 함께 반환한다")
    void refundsPriceAndBuyerFeeImprovement() {
        // given
        Order buyOrder = orderOf(5L, OrderSide.BUY, 5_030L);
        Order sellOrder = orderOf(3L, OrderSide.SELL, 5_000L);
        Wallet buyerWallet = walletRepository.findWithLockByMemberId(5L).orElseThrow();

        // when
        settler.settle(tradeOf(1L), buyOrder, sellOrder, 5_000L, 10L);

        // then — 대금 300,000unit + 수수료 750unit
        verify(buyerWallet).releaseReserved(300_750L);
    }

    @Test
    @DisplayName("첫 매수: 매수자 Holding이 없으면 빈 보유 행을 저장하고 체결 수량을 더한다")
    void createsHoldingForFirstBuyer() {
        // given
        Order buyOrder = orderOf(5L, OrderSide.BUY, 5_030L);
        Order sellOrder = orderOf(3L, OrderSide.SELL, 5_000L);
        when(holdingRepository.findWithLockByMemberIdAndPlayerId(5L, PLAYER_ID))
                .thenReturn(Optional.empty());
        when(holdingRepository.save(any(Holding.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // when
        settler.settle(tradeOf(1L), buyOrder, sellOrder, 5_000L, 10L);

        // then
        ArgumentCaptor<Holding> captor = ArgumentCaptor.forClass(Holding.class);
        verify(holdingRepository).save(captor.capture());
        Holding created = captor.getValue();
        assertEquals(5L, created.getMemberId());
        assertEquals(PLAYER_ID, created.getPlayerId());
        assertEquals(10L, created.getQuantity());
        assertEquals(50_000_000L, created.getTotalCost());
    }

    @Test
    @DisplayName("체결 한 건은 지갑·보유량·평균원가와 균형 잡힌 거래 기록을 함께 갱신한다")
    @SuppressWarnings("unchecked")
    void settlesStateAndRecordsBalancedTransactions() {
        Order buyOrder = orderOf(5L, OrderSide.BUY, 5_030L);
        Order sellOrder = orderOf(3L, OrderSide.SELL, 5_000L);

        Wallet buyerWallet = newInstance(Wallet.class);
        buyerWallet.deposit(50_425_750L);
        buyerWallet.reserve(50_425_750L);
        Wallet sellerWallet = newInstance(Wallet.class);

        Holding buyerHolding = Holding.createEmpty(5L, PLAYER_ID);
        Holding sellerHolding = Holding.createEmpty(3L, PLAYER_ID);
        sellerHolding.addBought(100L, 500_000_000L);
        sellerHolding.reserve(10L);

        when(walletRepository.findWithLockByMemberId(5L)).thenReturn(Optional.of(buyerWallet));
        when(walletRepository.findWithLockByMemberId(3L)).thenReturn(Optional.of(sellerWallet));
        when(holdingRepository.findWithLockByMemberIdAndPlayerId(5L, PLAYER_ID))
                .thenReturn(Optional.of(buyerHolding));
        when(holdingRepository.findWithLockByMemberIdAndPlayerId(3L, PLAYER_ID))
                .thenReturn(Optional.of(sellerHolding));

        Trade trade = tradeOf(99L);

        settler.settle(trade, buyOrder, sellOrder, 5_000L, 10L);

        assertAll(
                () -> assertEquals(300_750L, buyerWallet.getBalance()),
                () -> assertEquals(0L, buyerWallet.getLockedBalance()),
                () -> assertEquals(49_875_000L, sellerWallet.getBalance()),
                () -> assertEquals(0L, sellerWallet.getLockedBalance()),
                () -> assertEquals(10L, buyerHolding.getQuantity()),
                () -> assertEquals(50_000_000L, buyerHolding.getTotalCost()),
                () -> assertEquals(90L, sellerHolding.getQuantity()),
                () -> assertEquals(0L, sellerHolding.getLockedQuantity()),
                () -> assertEquals(450_000_000L, sellerHolding.getTotalCost())
        );
        verify(trade).recordSellerCostBasis(50_000_000L);

        ArgumentCaptor<List<EntryLine>> transactionCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(accountTransactionService).record(eq(99L), transactionCaptor.capture());
        List<EntryLine> lines = transactionCaptor.getValue();

        assertAll(
                () -> assertEquals(5, lines.size()),
                () -> assertEquals(0L, lines.stream()
                        .mapToLong(EntryLine::cashDelta).sum()),
                () -> assertEquals(0L, lines.stream()
                        .mapToLong(EntryLine::shareDelta).sum()),
                () -> assertEquals(TransactionReason.TRADE, lines.get(0).reason()),
                () -> assertEquals(AccountType.USER, lines.get(0).accountType()),
                () -> assertEquals(-50_000_000L, lines.get(0).cashDelta()),
                () -> assertEquals(10L, lines.get(0).shareDelta()),
                () -> assertEquals(TransactionReason.FEE, lines.get(4).reason()),
                () -> assertEquals(AccountType.FEE_SINK, lines.get(4).accountType()),
                () -> assertEquals(250_000L, lines.get(4).cashDelta())
        );
    }

    @Test
    @DisplayName("매수·매도 주문은 각자 접수 시점의 수수료율 스냅샷으로 정산한다")
    @SuppressWarnings("unchecked")
    void usesEachOrdersOwnFeeRateSnapshot() {
        Order buyOrder = orderOf(5L, OrderSide.BUY, 5_000L);
        Order sellOrder = orderOf(3L, OrderSide.SELL, 5_000L);
        when(sellOrder.getFeeRateSnapshotBp()).thenReturn(50);

        settler.settle(tradeOf(100L), buyOrder, sellOrder, 5_000L, 10L);

        ArgumentCaptor<List<EntryLine>> transactionCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(accountTransactionService).record(eq(100L), transactionCaptor.capture());
        List<EntryLine> lines = transactionCaptor.getValue();

        assertAll(
                () -> assertEquals(-125_000L, lines.get(2).cashDelta()),
                () -> assertEquals(-250_000L, lines.get(3).cashDelta()),
                () -> assertEquals(375_000L, lines.get(4).cashDelta())
        );
    }

    @Test
    @DisplayName("매도자의 보유 행이 없으면 빈 행을 만들지 않고 정산을 중단한다")
    void rejectsMissingSellerHolding() {
        Order buyOrder = orderOf(5L, OrderSide.BUY, 5_030L);
        Order sellOrder = orderOf(3L, OrderSide.SELL, 5_000L);
        when(holdingRepository.findWithLockByMemberIdAndPlayerId(3L, PLAYER_ID))
                .thenReturn(Optional.empty());

        assertThrows(IllegalStateException.class,
                () -> settler.settle(tradeOf(101L), buyOrder, sellOrder, 5_000L, 10L));

        verify(holdingRepository, never()).save(any(Holding.class));
        verify(accountTransactionService, never()).record(anyLong(), any());
    }

    private static Trade tradeOf(long tradeId) {
        Trade trade = mock(Trade.class);
        when(trade.getId()).thenReturn(tradeId);
        return trade;
    }

    private static <T> T newInstance(Class<T> type) {
        try {
            Constructor<T> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("cannot instantiate fixture: " + type.getSimpleName(), exception);
        }
    }
}
