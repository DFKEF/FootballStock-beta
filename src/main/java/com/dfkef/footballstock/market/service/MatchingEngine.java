package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.event.TradeExecutedEvent;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.user.service.NotificationService;
import com.dfkef.footballstock.user.dto.NotificationCreateData;
import com.dfkef.footballstock.user.domain.NotificationType;
import com.dfkef.footballstock.global.common.Money;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 체결 루프 — 4단계 가격-시간 우선 매칭의 핵심 서비스.
 * <p>
 * {@link OrderService}의 트랜잭션 <b>안에서</b> 호출된다 — 이 클래스 자체는
 * {@code @Transactional}을 붙이지 않는다. 트랜잭션의 주인은 항상 {@code OrderService}다.
 * <p>
 * <b>호출하는 곳</b> — {@code OrderService.placeOrder}(주문 저장 직후 같은 트랜잭션).
 */
@Component
@Slf4j
public class MatchingEngine {

    private final OrderRepository orderRepository;
    private final TradeRepository tradeRepository;
    private final TradeSettler tradeSettler;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;
    private final NotificationService notificationService;

    /**
     * 체결 의존성과 커밋 후 처리할 이벤트 발행기를 연결한다.
     *
     * @param orderRepository 매칭할 반대편 주문 조회 저장소
     * @param tradeRepository 체결 저장소
     * @param tradeSettler 체결 정산기
     * @param clock 체결 시각 기준
     * @param eventPublisher 체결 이벤트 발행기
     * @param notificationService 체결 알림 생성기. 아래 보조 생성자들은 {@code null}을 넘겨 알림을 만들지 않는다
     */
    @Autowired
    public MatchingEngine(
            OrderRepository orderRepository,
            TradeRepository tradeRepository,
            TradeSettler tradeSettler,
            Clock clock,
            ApplicationEventPublisher eventPublisher,
            NotificationService notificationService
    ) {
        this.orderRepository = orderRepository;
        this.tradeRepository = tradeRepository;
        this.tradeSettler = tradeSettler;
        this.clock = clock;
        this.eventPublisher = eventPublisher;
        this.notificationService = notificationService;
    }

    /**
     * 이벤트 연결이 필요하지 않은 독립 매칭 실행에 사용한다.
     * <p>
     * 운영 코드는 위의 {@code @Autowired} 생성자를 쓰고, 이 생성자를 쓰는 운영 코드는 없다.
     *
     * @param orderRepository 매칭할 반대편 주문 조회 저장소
     * @param tradeRepository 체결 저장소
     * @param tradeSettler 체결 정산기
     * @param clock 체결 시각 기준
     */
    public MatchingEngine(
            OrderRepository orderRepository,
            TradeRepository tradeRepository,
            TradeSettler tradeSettler,
            Clock clock
    ) {
        this(orderRepository, tradeRepository, tradeSettler, clock, event -> { }, null);
    }

    /** 기존 독립 실행용 이벤트 발행 생성자를 유지한다. 알림 서비스 없이 만들어 체결 알림은 만들지 않는다. 쓰는 곳: 테스트. */
    public MatchingEngine(OrderRepository orderRepository, TradeRepository tradeRepository,
            TradeSettler tradeSettler, Clock clock, ApplicationEventPublisher eventPublisher) {
        this(orderRepository, tradeRepository, tradeSettler, clock, eventPublisher, null);
    }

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
     *   tradeSettler.settle(trade, ...)                 // 돈·주식·수수료·거래 기록
     *   양쪽 주문 remaining/status 갱신 (0이면 FILLED)
     * }</pre>
     * 체결마다 {@code TradeExecutedEvent}를 발행하지만, 실시간 봉 반영은 주문 트랜잭션이 커밋된 뒤에만 일어난다
     * ({@code AfterCommitTradeEventListener}).
     * <p>
     * <b>호출하는 곳</b> — {@code OrderService.placeOrder}(사용자·봇 공통).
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

            // 지정가 안에서 체결할 상대가 없으면 남은 잔량은 호가창에 대기한다.
            if (bestOrder == null) {
                break;
            }

            // 체결가는 먼저 대기하던 상대 주문(maker)의 가격이다(§4.2).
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

            tradeSettler.settle(trade, buyOrder, sellOrder, price, tradeQuantity);

            // 실제 체결 당사자별 알림도 주문 트랜잭션에 포함한다. 금액은 체결가 × 수량을 unit으로 바꾼 값이다.
            if (notificationService != null) {
                long amountUnit = Math.multiplyExact(Math.multiplyExact(price, tradeQuantity), Money.UNIT_PER_PT);
                String sourceKey = Long.toString(trade.getId());
                String playerName = incoming.getPlayer().getName();
                notificationService.createNotification(new NotificationCreateData(
                        buyOrder.getMember().getId(), NotificationType.TRADE_EXECUTED,
                        sourceKey, playerName, null, amountUnit, "매수"));
                notificationService.createNotification(new NotificationCreateData(
                        sellOrder.getMember().getId(), NotificationType.TRADE_EXECUTED,
                        sourceKey, playerName, null, amountUnit, "매도"));
            }

            /*
               Order 정보 업데이트
             */
            incoming.fill(tradeQuantity, now);
            bestOrder.fill(tradeQuantity, now);


            /*
                체결 정보 리스트에 저장
             */
            executedTradeList.add(trade);

            // 주문 트랜잭션이 커밋된 체결만 후속 실시간 집계로 전달한다.
            eventPublisher.publishEvent(new TradeExecutedEvent(
                    incoming.getPlayer().getId(),
                    price,
                    tradeQuantity,
                    now));
        }

        if (!executedTradeList.isEmpty()) {
            log.info("Order matching completed. orderId={}, playerId={}, tradeCount={}",
                    incoming.getId(), incoming.getPlayer().getId(), executedTradeList.size());
        }
        return executedTradeList;
    }
}
