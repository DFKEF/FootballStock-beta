package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.util.*;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 체결 1건의 정산 — 4단계 체결 경로의 핵심 서비스.
 * {@link MatchingEngine}이 트랜잭션 안에서 호출한다.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TradeSettler {

    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    private final AccountTransactionService accountTransactionService;

    /**
     * 체결 1건에 대해 양측의 지갑·보유량을 정산한다.
     * <p>
     * 명세:
     * <ol>
     *   <li>양쪽 wallet/holding 잠금 — 반드시 {@code member_id} 오름차순 (§6.1 데드락 방지)
     *   <li>매수자: 주문가 기준 예약금에서 체결 대금 소모(maker 가격 기준)
     *       → 가격 개선으로 남은 차액만 가용 잔액으로 반환 → 주식 증가
     *   <li>매도자: 예약된 보유량에서 체결 수량을 직접 소모 → 대금 증가
     *   <li>수수료를 양측 각각 부과 — 주문의 {@code feeRateSnapshotBp}(D22)로 unit
     *       올림 계산해 {@code FEE_SINK}로
     *   <li>{@code AccountTransactionService.record(...)}로 하나의 {@code 거래 그룹}에 기록
     *       (TRADE + FEE 행들, 합계 0)
     * </ol>
     *
     * @param trade     매도 원가를 기록할 체결
     * @param buyOrder  매수 주문
     * @param sellOrder 매도 주문
     * @param price     체결 가격(maker 가격)
     * @param quantity  체결 수량
     */
    public void settle(Trade trade, Order buyOrder, Order sellOrder, long price, long quantity) {
        Map<OrderSide, Wallet> walletBySide = new EnumMap<>(OrderSide.class);
        Map<OrderSide, Holding> holdingBySide = new EnumMap<>(OrderSide.class);
        List<EntryLine> transactionList = new ArrayList<>();

        Stream.of(buyOrder, sellOrder)
                .sorted(Comparator.comparingLong(order -> order.getMember().getId()))
                .forEachOrdered(order -> {
                    long memberId = order.getMember().getId();
                    long playerId = order.getPlayer().getId();

                    walletBySide.put(order.getSide(),
                            walletRepository.findWithLockByMemberId(memberId)
                                    .orElseThrow(() -> new IllegalStateException(
                                            "wallet not found. memberId=" + memberId
                                    )));

                    Holding holding = holdingRepository
                            .findWithLockByMemberIdAndPlayerId(memberId, playerId)
                            .orElseGet(() -> {
                                if (order.getSide() == OrderSide.SELL) {
                                    throw new IllegalStateException(
                                            "holding not found. memberId=" + memberId
                                                    + " playerId=" + playerId
                                    );
                                }

                                return holdingRepository.save(Holding.createEmpty(memberId, playerId));
                            });
                    holdingBySide.put(order.getSide(), holding);
                });

        Wallet buyerWallet = walletBySide.get(OrderSide.BUY);
        Wallet sellerWallet = walletBySide.get(OrderSide.SELL);
        Holding buyerHolding = holdingBySide.get(OrderSide.BUY);
        Holding sellerHolding = holdingBySide.get(OrderSide.SELL);

        long reservedTradeAmountUnit =
                Money.ptToUnit(Math.multiplyExact(buyOrder.getPrice(), quantity));

        long tradeAmountUnit =
                Money.ptToUnit(Math.multiplyExact(price, quantity));

        long reservedBuyerFeeUnit = Money.feeCeilUnit(
                reservedTradeAmountUnit,
                buyOrder.getFeeRateSnapshotBp()
        );

        long buyerFeeUnit = Money.feeCeilUnit(
                tradeAmountUnit,
                buyOrder.getFeeRateSnapshotBp()
        );

        long refundUnit = (reservedTradeAmountUnit + reservedBuyerFeeUnit)
                - (tradeAmountUnit + buyerFeeUnit);

        /*
            대금 거래 부분
         */

        // 실제 체결대금은 매도자에게 넘어가므로 예약금에서 소모하고 가용 잔액으로 돌리지 않는다.
        buyerWallet.settleReserved(tradeAmountUnit);
        buyerWallet.settleReserved(buyerFeeUnit);

        // 매수 지정가보다 싸게 체결된 경우, 대금과 수수료의 예약 차액을 함께 반환한다.
        if (refundUnit > 0) {
            buyerWallet.releaseReserved(refundUnit);
        }
        sellerWallet.deposit(tradeAmountUnit);

        /*
            주식 거래
         */
        buyerHolding.addBought(quantity, tradeAmountUnit);
        long sellerCostBasisUnit = sellerHolding.removeSold(quantity);
        trade.recordSellerCostBasis(sellerCostBasisUnit);

        EntryLine buyerTradeTransaction = new EntryLine(
                TransactionReason.TRADE,
                AccountType.USER,
                buyOrder.getMember(),
                buyOrder.getPlayer(),
                -tradeAmountUnit,
                quantity
        );
        transactionList.add(buyerTradeTransaction);

        EntryLine sellerTradeTransaction = new EntryLine(
                TransactionReason.TRADE,
                AccountType.USER,
                sellOrder.getMember(),
                sellOrder.getPlayer(),
                tradeAmountUnit,
                -quantity
        );
        transactionList.add(sellerTradeTransaction);

        /*
            수수료 부과
         */
        long sellerFeeUnit = Money.feeCeilUnit(
                tradeAmountUnit,
                sellOrder.getFeeRateSnapshotBp()
        );

        EntryLine buyerFeeTransaction = new EntryLine(
                TransactionReason.FEE,
                AccountType.USER,
                buyOrder.getMember(),
                buyOrder.getPlayer(),
                -buyerFeeUnit,
                0
        );
        transactionList.add(buyerFeeTransaction);

        sellerWallet.withdraw(sellerFeeUnit);
        EntryLine sellerFeeTransaction = new EntryLine(
                TransactionReason.FEE,
                AccountType.USER,
                sellOrder.getMember(),
                sellOrder.getPlayer(),
                -sellerFeeUnit,
                0
        );
        transactionList.add(sellerFeeTransaction);

        EntryLine feeSinkTransaction = new EntryLine(
                TransactionReason.FEE,
                AccountType.FEE_SINK,
                null,
                buyOrder.getPlayer(),
                buyerFeeUnit + sellerFeeUnit,
                0
        );
        transactionList.add(feeSinkTransaction);


        /*
            장부에 전체 기록
         */

        accountTransactionService.record(trade.getId(), transactionList);
        log.info(
                "Trade settlement completed. tradeId={}, buyOrderId={}, sellOrderId={}, price={}, quantity={}",
                trade.getId(), buyOrder.getId(), sellOrder.getId(), price, quantity);
    }
}
