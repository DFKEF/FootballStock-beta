package com.dfkef.footballstock.bot.strategy;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** {@link BotStrategy}가 모든 전략에 제공하는 공통 계약을 검증한다. */
class BotStrategyTest {

    @Test
    @DisplayName("JSON 소수 비율을 모든 전략이 사용하는 BP 단위로 변환한다")
    void convertsDecimalRateToBp() {
        JsonNode params = new ObjectMapper().readTree("""
                {"dumpRate":0.05,"dumpPortion":0.5}
                """);

        assertEquals(500, BotStrategy.rateBp(params, "dumpRate"));
        assertEquals(5_000, BotStrategy.rateBp(params, "dumpPortion"));
    }
}
