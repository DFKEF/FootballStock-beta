package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 체결 1건의 정산 — <b>본인 구현 대상</b>.
 * {@link MatchingEngine}이 트랜잭션 안에서 호출한다.
 */
@Component
@RequiredArgsConstructor
public class TradeSettler {

    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    // TODO Week 2: AccountTransactionService 주입

    /**
     * 체결 1건에 대해 양측의 지갑·보유량을 정산한다.
     * <p>
     * 명세:
     * <ol>
     *   <li>양쪽 wallet/holding 잠금 — 반드시 {@code member_id} 오름차순 (§6.1 데드락 방지)
     *   <li>매수자: 예약 해제(주문 가격 기준) → 체결 대금 차감(maker 가격 기준 —
     *       차액은 환불) → 주식 증가
     *   <li>매도자: 보유 예약 해제 → 주식 감소 → 대금 증가
     *   <li>수수료를 양측 각각 부과 — 주문의 {@code feeRateSnapshotBp}(D22)로 unit
     *       올림 계산해 {@code FEE_SINK}로
     *   <li>{@code AccountTransactionService.record(...)}로 하나의 {@code 거래 그룹}에 기록
     *       (TRADE + FEE 행들, 합계 0)
     * </ol>
     *
     * @param buyOrder  매수 주문
     * @param sellOrder 매도 주문
     * @param price     체결 가격(maker 가격)
     * @param quantity  체결 수량
     */
    public void settle(Order buyOrder, Order sellOrder, long price, long quantity) {
        throw new UnsupportedOperationException("TODO Week 2 - 본인 구현");
    }
}
