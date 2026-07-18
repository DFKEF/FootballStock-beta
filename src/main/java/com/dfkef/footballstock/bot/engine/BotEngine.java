package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.market.service.OrderService;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 봇 엔진 — §7.1b 스레드 모델을 따른다.
 * <p>
 * {@code @Scheduled}(관리형 스레드 풀) 하나가 봇을 "순차 순회"한다 — 봇마다
 * 별도 스레드를 띄우거나 {@code sleep}하지 않는다. 반응 지연은 스레드가 아니라
 * {@link BotContextFactory}의 데이터 필터로 구현한다 (D31).
 * <p>
 * 주문 위생 규칙: cancel-replace 방식, TTL 60초, 선수·방향별 활성 주문은 3건
 * 이하로 유지한다 — 지키지 않으면 예약 자산이 무한히 잠긴다.
 */
@Component
@RequiredArgsConstructor
public class BotEngine {

    private final BotContextFactory botContextFactory;
    private final OrderService orderService;
    private final Clock clock;
    // TODO Week 3: 봇 목록(member role=BOT + 파라미터) 로딩

    /**
     * 활성 봇을 한 바퀴 순회하며 각자 주문을 재평가한다.
     * <p>
     * TODO Week 3: {@code @Scheduled(fixedDelay = ...)} + {@code @EnableScheduling}으로
     * 등록하고, 틱 위상 지터 2~5초를 적용할 것 (D31). 절차:
     * <pre>{@code
     * for (bot : activeBots) {           // bot_intensity=OFF 선수는 스킵 (D10)
     *     ctx = botContextFactory.create(bot);
     *     intents = bot.strategy.evaluate(ctx);
     *     기존 활성 주문 cancel-replace → orderService.placeOrder(bot.memberId, ...)
     *     // 유저와 같은 경로를 탄다 (D9)
     * }
     * }</pre>
     */
    public void tick() {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
