package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 시장조성자(MM) (§7.2) — 최근 체결가(없으면 상장가) ±스프레드로 양방향 호가를
 * 상시 유지하며 재고 한도를 관리한다.
 * <p>
 * 유동성을 보증하는 역할이라 실적 투자자와 함께 사수 대상이다. 초기 국고 물량
 * 30%와 운영 현금을 배정받는다 (§3.2).
 */
@Component
public class MarketMakerStrategy implements BotStrategy {

    /**
     * TODO Week 3: 구현.
     */
    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
