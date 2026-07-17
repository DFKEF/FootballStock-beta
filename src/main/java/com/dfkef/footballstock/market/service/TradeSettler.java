package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * ★★ 체결 1건의 정산 — 본인 구현. MatchingEngine이 트랜잭션 안에서 호출.
 */
@Component
@RequiredArgsConstructor
public class TradeSettler {

    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    // TODO Week 2: LedgerService 주입

    /**
     * ★ 명세:
     *   1. 양쪽 wallet/holding 잠금 — 반드시 member_id 오름차순 (§6.1 데드락 방지)
     *   2. 매수자: 예약 해제(주문 가격 기준) → 체결 대금 차감(maker 가격 기준 — 차액 환불) → 주식 +
     *   3. 매도자: 보유 예약 해제 → 주식 − → 대금 +
     *   4. 수수료 양측 각각 — 주문의 feeRateSnapshotBp(D22), unit 올림 → FEE_SINK
     *   5. LedgerService.record(...) — 하나의 txn_group으로 (TRADE + FEE 행들, Σ=0)
     */
    public void settle(Order buyOrder, Order sellOrder, long price, long quantity) {
        throw new UnsupportedOperationException("TODO Week 2 ★ 본인 구현");
    }
}
