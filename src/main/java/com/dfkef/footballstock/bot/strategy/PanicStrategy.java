package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 공포형 투자자 (§7.2) — 부상·퇴장·벤치에 과잉 투매, 회복 느림. 컷 순서 1번. */
@Component
@RequiredArgsConstructor
public class PanicStrategy implements BotStrategy {

    private final FairValueCalculator fairValueCalculator;

    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        // TODO Week 3
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
