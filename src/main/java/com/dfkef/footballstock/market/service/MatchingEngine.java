package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 체결 루프 — 4단계 가격-시간 우선 매칭의 핵심 서비스.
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
    private final Clock clock;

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
     *   trade ← TradeRepository.save(...)               // ID 발급
     *   tradeSettler.settle(trade.id, ...)              // 돈·주식·수수료·원장 기록
     *   양쪽 주문 remaining/status 갱신 (0이면 FILLED)
     * }</pre>
     *
     * @param incoming 방금 접수된 주문
     * @return 이번 매칭에서 발생한 체결 목록
     */
    public List<Trade> match(Order incoming) {

        List<Trade> executedTradeList = new ArrayList<>();

        while(incoming.getRemainingQuantity() > 0) {

            OrderSide counterSide = incoming.getSide() == OrderSide.BUY
                    ? OrderSide.SELL
                    : OrderSide.BUY;

            /*
                반대편 최우선 호가 불러오기
             */
            Order bestOrder =
                    orderRepository.findBestCounterOrderForUpdate(
                            incoming.getPlayer().getId(),
                            counterSide.name(),
                            incoming.getPrice()
                    ).orElse(null);

            if (bestOrder == null) {
                break;
            }

            long price = bestOrder.getPrice();
            long tradeQuantity = Math.min(bestOrder.getRemainingQuantity(), incoming.getRemainingQuantity());
            Instant now = clock.instant();

            /*
                주문 종류 구분
             */

            Order buyOrder = incoming.getSide() == OrderSide.BUY
                    ? incoming
                    : bestOrder;

            Order sellOrder = incoming.getSide() == OrderSide.SELL
                    ? incoming
                    : bestOrder;

            /*
                체결 실행
             */
            Trade trade = tradeRepository.save(Trade.builder()
                    .playerId(incoming.getPlayer().getId())
                    .buyOrderId(buyOrder.getId())
                    .sellOrderId(sellOrder.getId())
                    .price(price)
                    .quantity(tradeQuantity)
                    .buyerId(buyOrder.getMember().getId())
                    .sellerId(sellOrder.getMember().getId())
                    .executedAt(now)
                    .build());

            tradeSettler.settle(trade.getId(), buyOrder, sellOrder, price, tradeQuantity);

            /*
               Order 정보 업데이트
             */
            incoming.fill(tradeQuantity, now);
            bestOrder.fill(tradeQuantity, now);


            /*
                체결 정보 리스트에 저장
             */
            executedTradeList.add(trade);
        }

        return executedTradeList;
    }
}
