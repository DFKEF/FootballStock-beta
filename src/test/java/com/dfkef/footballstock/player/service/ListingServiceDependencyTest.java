package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ListingServiceDependencyTest {

    @Test
    @DisplayName("자동 상장 조립기는 선수 시즌 통계 Provider를 생성자 의존성으로 유지한다")
    void keepsPlayerSeasonStatsProviderAsRequiredDependency() throws NoSuchFieldException {
        Field field = ListingService.class.getDeclaredField("playerSeasonStatsProvider");

        assertEquals(PlayerSeasonStatsProvider.class, field.getType());
        assertTrue(Modifier.isFinal(field.getModifiers()));
    }
}
