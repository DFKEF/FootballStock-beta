package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 체결 루프 — 프로젝트의 심장. <b>본인 구현 대상</b>.
 * <p>
 * {@link OrderService}의 트랜잭션 <b>안에서</b> 호출된다 — 이 클래스 자체는
 * {@code @Transactional}을 붙이지 않는다. 트랜잭션의 주인은 항상 {@code OrderService}다.
 */
@Component
@RequiredArgsConstructor
public class MatchingEngine {

    private final OrderRepository orderRepository;
    private final TradeRepository tradeRepository;
    private final TradeSettler tradeSettler;

    /**
     * 들어온 주문을 반대편 호가와 매칭한다.
     * <p>
     * §6.2의 매칭 루프 — 아래 순서가 곧 명세다:
     * <pre>{@code
     * LOOP:
     *   best ← 반대편 최우선 호가 FOR UPDATE
     *          (ORDER BY price, created_at, id — D21 tie-break)
     *   IF best 없음 OR 가격 미충족 → BREAK
     *   체결 가격 = best(maker)의 가격                    (§4.2 — incoming 가격이 아니다!)
     *   체결 수량 = min(양쪽 remaining)
     *   tradeSettler.settle(...)                        // 돈·주식·수수료·거래 기록
     *   양쪽 주문 remaining/status 갱신 (0이면 FILLED)
     * }</pre>
     *
     * @param incoming 방금 접수된 주문
     * @return 이번 매칭에서 발생한 체결 목록
     */
    public List<Trade> match(Order incoming) {
        throw new UnsupportedOperationException("TODO Week 2 - 본인 구현 (§6.2 LOOP)");
    }
}
