package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 실적 투자자 (§7.2) — 가격을 펀더멘털에 묶는 닻. 컷 순서 최후순위 (사수 대상).
 * E[s]를 최근 실적으로 견실하게 추정, 공정가 대비 싸면 매수·비싸면 매도. 민감도 낮음·지평 김.
 */
@Component
@RequiredArgsConstructor
public class ValueInvestorStrategy implements BotStrategy {

    private final FairValueCalculator fairValueCalculator;

    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        // TODO Week 3
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
