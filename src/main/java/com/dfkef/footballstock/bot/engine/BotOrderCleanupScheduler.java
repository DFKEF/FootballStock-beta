package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.bot.service.BotOrderService;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 봇 주문 TTL 청소기 — 미관리 옛 주문과 OFF·은퇴 봇의 잔량을 걷는다 (§7.1b 주문 위생).
 * <p>
 * 활성 모멘텀·패닉과 근거에 연결된 관리 주문은 나이만으로 취소하지 않는다.
 * OFF·{@code RETIRED}는 정상 취소로 예약을 반환하고, 나머지는 만료된 미관리 잔량만 취소한다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BotOrderCleanupScheduler {

    /** 청소 주기(ms). TTL이 초 단위라 분 단위보다 촘촘하게 돈다. */
    private static final long TICK_MILLIS = 10_000L;

    /** 미관리 봇 주문 TTL(초) 설정 키. 유효한 관리 주문에는 적용하지 않는다. */
    private static final String ORDER_TTL_SECONDS = "bot_order_ttl_seconds";

    private final OrderRepository orderRepository;
    private final BotOrderService botOrderService;
    private final MarketConfigService marketConfigService;
    private final Clock clock;

    /**
     * 만료 미관리 주문 또는 OFF·은퇴 봇의 잔량을 회원·종목 조합 단위로 취소한다.
     * <p>
     * 처리 순서:
     * <ol>
     *   <li>{@code bot_order_ttl_seconds}로 만료 기준 시각을 만든다 (주입된 {@link Clock} 기준)
     *   <li>만료 미관리 주문이나 OFF·은퇴 잔량을 가진 회원·종목 조합을 조회한다 — 주문 행이 아니라
     *       조합이다. {@code cancelExpiredBotOrders}가 같은 선수 락 안에서 취소 대상을 재검증한다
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
                botOrderService.cancelExpiredBotOrders(
                        owner.memberId(), owner.playerId(), clock.instant().minusSeconds(orderTtlSeconds));
            } catch (RuntimeException exception) {
                log.warn("bot order ttl sweep failed. botId={} playerId={}",
                        owner.memberId(), owner.playerId(), exception);
            }
        });
    }
}
