package com.dfkef.footballstock.global.common;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link MarketConfigService} 스펙 테스트 (TDD RED).
 * <p>
 * 검증 규칙 (§3.5/§5, DOMAIN-MODEL-MAP §2 G): market_config는 튜닝 파라미터를 전부
 * 문자열로 저장하고, 서비스가 읽을 때 타입 변환한다. 시드 데이터가 §3.5 초기값을
 * 미리 넣어두므로 <b>키가 없으면 예외</b>다 — 조용히 기본값을 돌려주면 시드 누락
 * 버그가 잘못된 경제 파라미터로 숨어버린다.
 * <p>
 * 키 이름은 시드 데이터 작성 시 확정된다. 이 테스트는 특정 키 이름이 아니라
 * "저장소의 값을 그대로 파싱해 돌려준다"는 규약만 검증한다.
 * <p>
 * <b>추가할 케이스 (스펙 미확정):</b>
 * <ul>
 *   <li>숫자가 아닌 값이 저장된 경우의 예외 정책</li>
 *   <li>키 없음 예외의 구체 타입 확정 후 타입 단언 강화</li>
 * </ul>
 */
@Disabled("3단계: 시장 설정 저장소와 조회 서비스 구현 후 활성화")
class MarketConfigServiceTest {

    private final MarketConfigRepository marketConfigRepository = mock(MarketConfigRepository.class);
    private final MarketConfigService service = new MarketConfigService(marketConfigRepository);

    /** MarketConfig는 보호 생성자만 있어(§3.3) getter를 스텁한 목으로 준비한다. */
    private void givenConfig(String key, String value) {
        MarketConfig config = mock(MarketConfig.class);
        when(config.getValue()).thenReturn(value);
        when(marketConfigRepository.findById(key)).thenReturn(Optional.of(config));
    }

    @Test
    @DisplayName("키 조회: 문자열로 저장된 값을 long으로 파싱해 돌려준다 (수수료율 0.25% = 25bp)")
    void getLongParsesStoredString() {
        // given — §3.5 초기값: 체결 수수료 양측 각 0.25% → basis point로 25
        givenConfig("fee_rate_bp", "25");

        // when · then
        assertEquals(25L, service.getLong("fee_rate_bp"));
        // 요청한 그 키로 조회했는지 — 다른 키를 읽고 우연히 맞는 값을 돌려주는 구현 차단
        verify(marketConfigRepository).findById("fee_rate_bp");
    }

    @Test
    @DisplayName("키 조회: 발행량 10,000주 — 자릿수가 큰 값도 그대로 파싱된다")
    void getLongParsesLargeValue() {
        // given — §3.5 초기값: 선수당 발행량 10,000주
        givenConfig("shares_per_player", "10000");

        // when · then
        assertEquals(10_000L, service.getLong("shares_per_player"));
    }

    @Test
    @DisplayName("없는 키: 기본값을 추측하지 않고 예외를 던진다")
    void missingKeyThrows() {
        // given — 시드가 넣지 않은 키 (repository 목은 기본으로 Optional.empty를 돌려준다)
        when(marketConfigRepository.findById("no_such_key")).thenReturn(Optional.empty());

        // when · then — 0이나 임의 기본값 반환 금지. 시드 누락은 시끄럽게 실패해야 한다
        // (구체 예외 타입은 구현 시 확정 — 최소한 RuntimeException 계열이어야 한다)
        RuntimeException exception = assertThrows(
                RuntimeException.class, () -> service.getLong("no_such_key"));
        assertFalse(exception instanceof UnsupportedOperationException,
                "TODO 예외가 키 누락 정책의 성공으로 처리되면 안 된다");
    }
}
