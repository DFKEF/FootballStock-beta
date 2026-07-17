package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.market.service.OrderService;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * §7.1b 스레드 모델 — @Scheduled(관리형 풀) 하나가 봇을 "순차 순회". 봇당 스레드·sleep 금지.
 * 반응 지연은 스레드가 아니라 BotContextFactory의 데이터 필터 (D31).
 * 주문 위생: cancel-replace, TTL 60초, 선수·방향별 활성 ≤ 3건 — 없으면 예약 자산 무한 잠김.
 */
@Component
@RequiredArgsConstructor
public class BotEngine {

    private final BotContextFactory botContextFactory;
    private final OrderService orderService;
    private final Clock clock;
    // TODO Week 3: 봇 목록(member role=BOT + 파라미터) 로딩

    // TODO Week 3: @Scheduled(fixedDelay = ...) + @EnableScheduling — 틱 위상 지터 2~5초 (D31)
    public void tick() {
        // for (bot : activeBots) {  ← bot_intensity=OFF 선수는 스킵 (D10)
        //     ctx = botContextFactory.create(bot);
        //     intents = bot.strategy.evaluate(ctx);
        //     기존 활성 주문 cancel-replace → orderService.placeOrder(bot.memberId, ...) — 유저와 같은 경로 (D9)
        // }
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
