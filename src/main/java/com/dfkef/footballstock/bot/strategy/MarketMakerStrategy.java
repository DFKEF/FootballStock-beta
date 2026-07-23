package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 시장조성 봇 (§7.2) — 최근 체결가(없으면 상장가) ±스프레드로 양방향 호가를
 * 내되, 재고·현금 한도에 걸리면 그쪽 수량을 줄이거나 생략한다.
 * <p>
 * <b>유동성을 "보증"하지 않고 "보완"한다</b> (D44). 보유 자산을 넘는 호가는 낼 수
 * 없다 — 5,030pt에 30주를 팔아 현금을 쥐어도 가격이 8,000pt로 오르면 같은 수량을
 * 되사기에 모자라므로, 그럴 땐 낼 수 있는 만큼만 낸다. 상장 직후에는 재고가
 * {@code maxInventory}에 꽉 차 있고 팔 유저도 없어 매도 전용으로 시작한다.
 * <p>
 * 초기 국고 물량 30%와 {@code LIQUIDITY_POOL}에서 발행된 운영 현금을 배정받는다
 * (§3.2). 그 자산과 거기서 나온 수익·배당은 개인 성과가 아니라 유동성 공급을
 * 위한 운영자산이므로 리더보드에서 제외된다 (D44).
 * <p>
 * 실적 투자자와 함께 사수 대상이다 — 이 봇이 없으면 호가창이 비어 체결 자체가
 * 일어나지 않는다.
 * <p>
 * 호가 공식·파라미터는 {@code BOT-DESIGN.md §2.4} 참조 (skew clamp, 수량 클램프).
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
