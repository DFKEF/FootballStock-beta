package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import tools.jackson.databind.JsonNode;

/**
 * D30 3겹 분리 중 <b>②행동</b>을 담당한다 — 전략당 클래스 1개로 만들고,
 * 봇의 개성(③)은 클래스가 아니라 파라미터 데이터로 표현한다.
 * <p>
 * 일반 전략의 {@link #evaluate}는 같은 입력에 같은 주문 의도를 돌려준다.
 * 지속 주문을 관리하는 전략은 {@link #manageOrders}에서 기존 주문과 회차를 정합화한다.
 * {@code bot_config.params}의 비율은 JSON 소수로 저장하고, 전략 계산에 들어갈 때
 * {@link #rateBp(JsonNode, String)}로 BP 정수로 바꾼다. 허용 범위는 파라미터마다
 * 의미가 다르므로 각 전략이 검증한다.
 * <p>
 * <b>구현</b> — {@code ValueInvestorStrategy}(VALUE), {@code MomentumStrategy}(MOMENTUM), {@code PanicStrategy}(PANIC), {@code MarketMakerStrategy}(MM).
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
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}이 고른 구현을 사용한다.
     * 모멘텀·패닉은 {@code BotOrderService.evaluateBotDecision}의 선수 락 안에서 평가한다.
     *
     * @param ctx 이 봇에게 지연 필터를 통과해 보이는 시장 스냅샷 (D31)
     * @return 신규 주문과 명시적으로 취소할 기존 주문을 구분한 판단. 빈 신규 목록은 기존 주문을 유지한다
     */
    Decision evaluate(BotContext ctx);

    /**
     * MM·Value의 기존 지속 주문 관리 경로인지 판단한다. 모멘텀·패닉의 Decision 경로와 별개다.
     * <p>
     * 참이면 {@code BotEngine}은 이 봇의 주문을 틱마다 취소하지 않고 {@link #manageOrders}만 부른다.
     * MM은 종목에 가격표 상태가 있을 때, Value는 이번 틱 전망이 있을 때 참을 돌려준다.
     * <b>호출하는 곳</b> — {@code BotEngine.tick} 4단계(봇마다).
     *
     * @param hasLadderState 종목에 {@code mm_ladder_state} 행이 있으면 참
     * @param forecast 이 봇의 Value 전망. VALUE 봇이 아니면 {@code null}
     * @return 지속 주문 흐름을 쓰면 참
     */
    default boolean managesOrders(boolean hasLadderState, Forecast forecast) {
        return false;
    }

    /**
     * 지속 주문 전략의 한 틱. 주문 접수·취소는 해당 전략이 OrderService를 통해 수행한다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}({@link #managesOrders}가 참인 봇). 예외는 엔진이 봇 단위로 격리한다.
     *
     * @param bot 이번 차례의 봇
     * @param forecast 이 봇의 Value 전망. MM이면 {@code null}
     * @param quantityPercent 강도 비율(%) — HIGH 100, LOW는 {@code bot_low_quantity_percent}
     */
    default void manageOrders(BotConfig bot, Forecast forecast, long quantityPercent) {
        throw new UnsupportedOperationException("strategy does not manage standing orders");
    }

    /**
     * LOW 종목에서 재고가 소진된 지속 주문 전략의 종료 처리.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(Value 전망이 있고 LOW이며 재고가 0인 봇). 현재는 Value만 구현한다.
     *
     * @param bot 은퇴시킬 봇
     */
    default void retire(BotConfig bot) {
        throw new UnsupportedOperationException("strategy does not manage standing orders");
    }
}
