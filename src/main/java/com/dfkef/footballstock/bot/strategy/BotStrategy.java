package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import java.util.List;
import tools.jackson.databind.JsonNode;

/**
 * D30 3겹 분리 중 <b>②행동</b>을 담당한다 — 전략당 클래스 1개로 만들고,
 * 봇의 개성(③)은 클래스가 아니라 파라미터 데이터로 표현한다.
 * <p>
 * 구현은 순수 함수에 가깝게 유지한다(같은 {@code ctx}에는 같은 결과) —
 * 재현성이 리플레이 테스트의 전제이기 때문이다 (D31).
 * {@code bot_config.params}의 비율은 JSON 소수로 저장하고, 전략 계산에 들어갈 때
 * {@link #rateBp(JsonNode, String)}로 BP 정수로 바꾼다. 허용 범위는 파라미터마다
 * 의미가 다르므로 각 전략이 검증한다.
 */
public interface BotStrategy {

    /**
     * 전략 비율 계산에 사용하는 BP(Basis Point) 분모.
     * 1BP는 0.01%, 100BP는 1%, 10,000BP는 100%다.
     */
    long BP_DENOMINATOR = 10_000L;

    /**
     * {@code bot_config.params}의 소수 비율을 BP 정수로 바꾼다.
     * 예를 들어 {@code 0.05 × 10,000 = 500BP}다.
     * BP보다 작은 정밀도가 들어오면 반올림하지 않고 실패시킨다.
     *
     * @param params 봇 전략 파라미터
     * @param name   변환할 파라미터 이름
     * @return BP 단위의 비율
     */
    static int rateBp(JsonNode params, String name) {
        return params.required(name)
                .decimalValue()
                .movePointRight(4)
                .intValueExact();
    }

    /**
     * 현재 시장 상황을 보고 주문 의도를 결정한다.
     *
     * @param ctx 이 봇에게 지연 필터를 통과해 보이는 시장 스냅샷 (D31)
     * @return 제출할 주문 의도 목록 (없으면 빈 리스트)
     */
    List<OrderIntent> evaluate(BotContext ctx);
}
