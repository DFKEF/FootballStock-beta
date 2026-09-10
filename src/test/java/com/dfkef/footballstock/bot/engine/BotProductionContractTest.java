package com.dfkef.footballstock.bot.engine;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.bot.dto.BotContext;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 테스트·이전 호출부만을 위한 우회 계약이 프로덕션 API에 다시 생기지 않도록 검증한다. */
class BotProductionContractTest {

    @Test
    @DisplayName("DTO와 Factory는 현재 정식 계약만 노출한다")
    void exposesOnlyCurrentProductionContracts() {
        assertAll(
                () -> assertEquals(1, BotContext.class.getConstructors().length),
                () -> assertEquals(1, NormalizedEvent.class.getConstructors().length),
                () -> assertFalse(Arrays.stream(BotContextFactory.class.getDeclaredMethods())
                        .anyMatch(method -> method.getName().equals("create")
                                && Arrays.equals(
                                        method.getParameterTypes(),
                                        new Class<?>[]{BotConfig.class}
                                )))
        );
    }
}
