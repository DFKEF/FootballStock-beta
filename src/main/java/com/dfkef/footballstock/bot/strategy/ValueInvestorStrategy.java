package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 실적 투자자 (§7.2) — 가격을 펀더멘털에 묶는 닻 역할. 시간이 부족해도 컷하지
 * 않는 사수 대상 전략이다.
 * <p>
 * {@code E[s]}를 최근 실적으로 견실하게 추정해, 공정가 대비 싸면 매수하고
 * 비싸면 매도한다. 민감도는 낮고 투자 지평은 길다.
 */
@Component
@RequiredArgsConstructor
public class ValueInvestorStrategy implements BotStrategy {

    private final FairValueCalculator fairValueCalculator;

    /**
     * TODO Week 3: 구현.
     */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
