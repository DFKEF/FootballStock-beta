package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.service.OrderService;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 봇 주문 TTL 청소기 — 접수된 지 오래된 봇 주문을 걷는다 (§7.1b 주문 위생).
 * <p>
 * {@link BotEngine}은 매 틱 cancel-replace로 자기 주문을 갈아치우므로 평소에는 이 청소기가
 * 걷을 것이 없다. 필요한 자리는 <b>엔진 순회에서 빠진 봇</b>이다 — OFF로 내려간 종목,
 * {@code RETIRED}로 바뀐 봇, 엔진이 멈춰 있던 구간의 주문은 아무도 취소하지 않는다.
 * 그대로 두면 예약 자산이 잠긴 채 호가창에 유령 호가가 남는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BotOrderTtlSweeper {

    /** 청소 주기(ms). TTL이 초 단위라 분 단위보다 촘촘하게 돈다. */
    private static final long TICK_MILLIS = 10_000L;

    /** 봇 주문 TTL(초) 설정 키 — 이 시간이 지난 활성 주문은 걷는다. */
    private static final String ORDER_TTL_SECONDS = "bot_order_ttl_seconds";

    private final OrderRepository orderRepository;
    private final OrderService orderService;
    private final MarketConfigService marketConfigService;
    private final Clock clock;

    /**
     * TTL이 지난 봇 주문을 회원·종목 조합 단위로 취소한다.
     * <p>
     * 처리 순서:
     * <ol>
     *   <li>{@code bot_order_ttl_seconds}로 만료 기준 시각을 만든다 (주입된 {@link Clock} 기준)
     *   <li>그 시각 이전에 접수된 봇 활성 주문의 회원·종목 조합을 조회한다 — 주문 행이 아니라
     *       조합이다. 취소는 조합 단위로 한 트랜잭션에 처리하는 것이 {@code cancelActiveOrders}의 계약이다
     *   <li>조합마다 취소한다. 한 봇의 실패가 남은 봇의 청소를 막지 않도록 여기서 잡는다 —
     *       실패한 조합은 주문이 그대로 남아 다음 틱에 다시 걸린다
     * </ol>
     */
    @Scheduled(fixedDelay = TICK_MILLIS)
    public void tick() {

        /*
            1단계: 만료 기준 시각을 만든다
         */
        long orderTtlSeconds = marketConfigService.getLong(ORDER_TTL_SECONDS);

        /*
            2단계: TTL이 지난 봇 주문의 회원·종목 조합을 조회한다
         */
        List<OrderRepository.BotOrderOwner> expiredOwnerList =
                orderRepository.findExpiredBotOrderOwners(clock.instant().minusSeconds(orderTtlSeconds));

        /*
            3단계: 조합마다 취소한다 — 실패는 그 조합만 다음 틱으로 미룬다
         */
        expiredOwnerList.forEach(owner -> {
            try {
                orderService.cancelActiveOrders(owner.memberId(), owner.playerId());
            } catch (RuntimeException exception) {
                log.warn("bot order ttl sweep failed. botId={} playerId={}",
                        owner.memberId(), owner.playerId(), exception);
            }
        });
    }
}
