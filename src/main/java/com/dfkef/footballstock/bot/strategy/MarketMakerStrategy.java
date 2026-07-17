package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 시장조성자 (§7.2) — 최근 체결가(없으면 상장가) ±스프레드 양방향 호가 상시 유지, 재고 한도 관리.
 * 유동성 보증 — 실적 투자자와 함께 사수 대상. 초기 국고 물량 30% + 운영 현금 배정 (§3.2).
 */
@Component
public class MarketMakerStrategy implements BotStrategy {

    @Override
    public List<OrderIntent> evaluate(BotContext ctx) {
        // TODO Week 3
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
