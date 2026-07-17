package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;

/**
 * D30 3겹 분리의 ②행동 — 전략당 클래스 1개, 봇 개성(③)은 파라미터 데이터로.
 * 순수 함수에 근접하게 유지 (같은 ctx → 같은 결과) — 재현성이 리플레이 테스트의 전제 (D31).
 */
public interface BotStrategy {

    List<OrderIntent> evaluate(BotContext ctx);
}
