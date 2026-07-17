package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * ★★★ 체결 루프 — 본인 구현. OrderService의 트랜잭션 "안에서" 호출된다
 * (자체 @Transactional 없음 — 트랜잭션 주인은 OrderService).
 */
@Component
@RequiredArgsConstructor
public class MatchingEngine {

    private final OrderRepository orderRepository;
    private final TradeRepository tradeRepository;
    private final TradeSettler tradeSettler;

    /**
     * ★ §6.2 LOOP — 이 주석이 곧 명세:
     *
     *   LOOP:
     *     best ← 반대편 최우선 호가 FOR UPDATE (ORDER BY price, created_at, id — D21 tie-break)
     *     IF best 없음 OR 가격 미충족 → BREAK
     *     체결 가격 = best(maker)의 가격 (§4.2 — incoming 가격 아님!)
     *     체결 수량 = min(양쪽 remaining)
     *     tradeSettler.settle(...) — 돈·주식·수수료·원장
     *     양쪽 주문 remaining/status 갱신 (0이면 FILLED)
     */
    public List<Trade> match(Order incoming) {
        throw new UnsupportedOperationException("TODO Week 2 ★ 본인 구현 (§6.2 LOOP)");
    }
}
