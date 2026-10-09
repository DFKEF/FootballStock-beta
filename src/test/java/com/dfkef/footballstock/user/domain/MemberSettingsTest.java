package com.dfkef.footballstock.user.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.user.dto.MemberSettingsRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 회원 설정의 기본값과 부분 변경을 검증한다. */
class MemberSettingsTest {

    @Test
    @DisplayName("제공한 알림·테마·차트만 변경하고 나머지 설정은 유지한다")
    void updatesOnlyProvidedSettings() {
        MemberSettings settings = new MemberSettings(1L);

        settings.update(new MemberSettingsRequest(false, null, null, true, Theme.DARK, ChartType.CANDLE));

        assertFalse(settings.isTradeNotificationEnabled());
        assertTrue(settings.isDividendNotificationEnabled());
        assertTrue(settings.isFixtureNotificationEnabled());
        assertTrue(settings.isPlayerStatusNotificationEnabled());
        assertEquals(Theme.DARK, settings.getTheme());
        assertEquals(ChartType.CANDLE, settings.getDefaultChart());
    }

    @Test
    @DisplayName("설정 JSON에서 생략된 항목은 유지하고 명시적 null과 잘못된 enum은 거절한다")
    void validatesPartialJson() {
        JsonMapper mapper = JsonMapper.builder().build();
        MemberSettingsRequest request = mapper.readValue("{\"theme\":\"DARK\"}", MemberSettingsRequest.class);
        MemberSettings settings = new MemberSettings(1L);
        settings.update(request);

        assertEquals(Theme.DARK, settings.getTheme());
        assertTrue(settings.isTradeNotificationEnabled());
        assertThrows(tools.jackson.core.JacksonException.class,
                () -> mapper.readValue("{\"theme\":null}", MemberSettingsRequest.class));
        assertThrows(tools.jackson.core.JacksonException.class,
                () -> mapper.readValue("{\"theme\":\"UNKNOWN\"}", MemberSettingsRequest.class));
    }
}
