package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.engine.BotContext;
import java.util.List;

/**
 * D30 3겹 분리 중 <b>②행동</b>을 담당한다 — 전략당 클래스 1개로 만들고,
 * 봇의 개성(③)은 클래스가 아니라 파라미터 데이터로 표현한다.
 * <p>
 * 구현은 순수 함수에 가깝게 유지한다(같은 {@code ctx}에는 같은 결과) —
 * 재현성이 리플레이 테스트의 전제이기 때문이다 (D31).
 */
public interface BotStrategy {

    /**
     * 현재 시장 상황을 보고 주문 의도를 결정한다.
     *
     * @param ctx 이 봇에게 지연 필터를 통과해 보이는 시장 스냅샷 (D31)
     * @return 제출할 주문 의도 목록 (없으면 빈 리스트)
     */
    List<OrderIntent> evaluate(BotContext ctx);
}
