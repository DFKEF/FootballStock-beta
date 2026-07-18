package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 공포형 투자자 (§7.2) — 부상·퇴장·벤치행에 과잉 반응해 투매하고, 회복은 느리다.
 * 시간 부족 시 가장 먼저 잘리는 컷 순서 1번 전략.
 */
@Component
@RequiredArgsConstructor
public class PanicStrategy implements BotStrategy {

    private final FairValueCalculator fairValueCalculator;

    /**
     * TODO Week 3: 구현.
     */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
