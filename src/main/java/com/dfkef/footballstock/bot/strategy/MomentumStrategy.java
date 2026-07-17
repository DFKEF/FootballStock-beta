package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import org.springframework.stereotype.Component;

/** 모멘텀 투자자 (§7.2) — 최근 체결가 추세 추종, 펀더멘털 무시. 오버슈트 생성 (재미 담당). */
@Component
public class MomentumStrategy implements BotStrategy {

    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        // TODO Week 3 (컷 순서 2번 — 공포형 다음으로 잘림)
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
