package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 모멘텀 투자자 (§7.2) — 최근 체결가 추세를 추종하고 펀더멘털은 무시한다.
 * 오버슈트를 만들어내는 재미 담당 전략. 시간 부족 시 컷 순서 2번(공포형 다음).
 */
@Component
public class MomentumStrategy implements BotStrategy {

    /**
     * TODO Week 3: 구현.
     */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
