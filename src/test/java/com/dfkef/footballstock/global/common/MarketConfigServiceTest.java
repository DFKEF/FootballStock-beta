package com.dfkef.footballstock.global.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.List;
import com.dfkef.footballstock.market.dto.MarketConfigResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@link MarketConfigService} 스펙 테스트.
 * <p>
 * 검증 규칙 (§3.5/§5, DOMAIN-MODEL-MAP §2 G): market_config는 튜닝 파라미터를 전부
 * 문자열로 저장하고, 서비스가 읽을 때 타입 변환한다. 시드 데이터가 §3.5 초기값을
 * 미리 넣어두므로 <b>키가 없으면 예외</b>다 — 조용히 기본값을 돌려주면 시드 누락
 * 버그가 잘못된 경제 파라미터로 숨어버린다.
 * <p>
 * 키 이름은 시드 데이터 작성 시 확정된다. 이 테스트는 특정 키 이름이 아니라
 * "저장소의 값을 그대로 파싱해 돌려준다"는 규약만 검증한다.
 */
class MarketConfigServiceTest {

    @Test
    void adminUpdateRejectsUnknownKeysBeforeChangingExistingValues() {
        MarketConfig config = newConfig("fee_rate_bp", "25");
        when(marketConfigRepository.findAll()).thenReturn(List.of(config));

        assertThrows(com.dfkef.footballstock.global.error.BusinessException.class,
                () -> service.updateSetting("unknown", "1"));
        assertEquals("25", config.getValue());
    }

    @Test
    void adminUpdateValidatesNumericRanges() {
        MarketConfig config = newConfig("fee_rate_bp", "25");
        when(marketConfigRepository.findAll()).thenReturn(List.of(config));

        assertThrows(com.dfkef.footballstock.global.error.BusinessException.class,
                () -> service.updateSetting("fee_rate_bp", "10001"));
        assertEquals("25", config.getValue());
    }

    @Test
    void adminUpdateAppliesBoundariesAndReportsRestartKeys() {
        MarketConfig fee = newConfig("fee_rate_bp", "25");
        MarketConfig low = newConfig("bot_low_quantity_percent", "50");
        MarketConfig polling = newConfig("live_polling_interval_millis", "300000");
        MarketConfig season = newConfig("League", "AUTUMN_SPRING");
        when(marketConfigRepository.findAll()).thenReturn(List.of(fee, low, polling, season));

        service.updateSetting("fee_rate_bp", "0");
        service.updateSetting("bot_low_quantity_percent", "100");
        service.updateSetting("live_polling_interval_millis", "1");
        MarketConfigResponse response = service.updateSetting("League", "SPRING_AUTUMN");

        assertEquals("0", fee.getValue());
        assertEquals("100", low.getValue());
        assertEquals("SPRING_AUTUMN", season.getValue());
        org.junit.jupiter.api.Assertions.assertTrue(response.restartRequiredKeys().contains("live_polling_interval_millis"));
        assertThrows(com.dfkef.footballstock.global.error.BusinessException.class,
                () -> service.updateSetting("live_polling_interval_millis", "0"));
        assertThrows(com.dfkef.footballstock.global.error.BusinessException.class,
                () -> service.updateSetting("League", "invalid"));
    }

    private MarketConfig newConfig(String key, String value) {
        MarketConfig config = new MarketConfig();
        org.springframework.test.util.ReflectionTestUtils.setField(config, "key", key);
        org.springframework.test.util.ReflectionTestUtils.setField(config, "value", value);
        return config;
    }

    private final MarketConfigRepository marketConfigRepository = mock(MarketConfigRepository.class);
    private final MarketConfigService service = new MarketConfigService(marketConfigRepository);

    /** 실제 저장 객체를 준비하고 저장소 경계만 대역으로 둔다. */
    private void givenConfig(String key, String value) {
        MarketConfig config = newConfig(key, value);
        when(marketConfigRepository.findById(key)).thenReturn(Optional.of(config));
    }

    @ParameterizedTest
    @CsvSource({"fee_rate_bp, 25", "shares_per_player, 10000", "long_boundary, 9223372036854775807"})
    @DisplayName("키 조회: 문자열로 저장된 값을 long으로 파싱해 돌려준다 (수수료율 0.25% = 25bp)")
    void getLongParsesStoredString(String key, long expected) {
        // given — §3.5 초기값: 체결 수수료 양측 각 0.25% → basis point로 25
        givenConfig(key, Long.toString(expected));

        // when · then
        assertEquals(expected, service.getLong(key));
        // 요청한 그 키로 조회했는지 — 다른 키를 읽고 우연히 맞는 값을 돌려주는 구현 차단
        verify(marketConfigRepository).findById(key);
    }

    @Test
    @DisplayName("없는 키: 기본값을 추측하지 않고 예외를 던진다")
    void missingKeyThrows() {
        // given — 시드가 넣지 않은 키 (repository 목은 기본으로 Optional.empty를 돌려준다)
        when(marketConfigRepository.findById("no_such_key")).thenReturn(Optional.empty());

        // when · then — 0이나 임의 기본값 반환 금지. 시드 누락은 시끄럽게 실패해야 한다
        IllegalStateException exception = assertThrows(
                IllegalStateException.class, () -> service.getLong("no_such_key"));
        assertEquals("market config not found. key=no_such_key", exception.getMessage());
    }
}
