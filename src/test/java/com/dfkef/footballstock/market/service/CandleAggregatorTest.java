package com.dfkef.footballstock.market.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyIterable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link CandleAggregator} — 봉 집계 배치 (DOMAIN-MODEL-MAP §2 D PriceCandle).
 * <p>
 * <b>픽스처 제약:</b> 집계의 입력·출력 통로가 둘 다 아직 없다 —
 * <ul>
 *   <li>입력: TradeRepository에 "구간 내 체결 조회" 메서드가 없어 체결을 깔아둘 수 없다</li>
 *   <li>출력: PriceCandleRepository에 UPSERT 메서드가 없고(TODO "native ON DUPLICATE KEY
 *       UPDATE"), PriceCandle은 protected 생성자뿐이라 기대 봉 픽스처도 못 만든다</li>
 * </ul>
 * 그래서 지금 표현 가능한 것은 "체결 0건이면 봉 행을 만들지 않는다(sparse)"의 절반뿐이다.
 * 아래 공백 목록의 손계산 오라클을 시그니처 확정 즉시 테스트로 승격할 것.
 *
 * <h2>시그니처 확정 후 추가할 케이스 (손계산 오라클 포함)</h2>
 * <ol>
 *   <li><b>1분봉 OHLCV 집계:</b> 체결 3건 —
 *       10:05:10Z 1,000pt 5주 / 10:05:40Z 1,010pt 3주 / 10:05:55Z 990pt 2주 →
 *       bucketStart 2026-07-22T10:05:00Z 봉 하나:
 *       시가 1,000(첫 체결)·고가 1,010·저가 990·종가 990(마지막 체결)·거래량 10주.
 *       구간 배정 기준은 executedAt이고 구간은 [bucketStart, bucketStart+1분)이다 —
 *       10:06:00Z 정각 체결은 다음 봉.</li>
 *   <li><b>UTC 버킷 경계:</b> executedAt 2026-07-22T23:59:59Z →
 *       일봉 bucketStart = 2026-07-22T00:00:00Z (UTC 자정, 로컬 시간대 금지).
 *       2026-07-22는 수요일이므로 주봉 bucketStart = 2026-07-20T00:00:00Z
 *       (ISO 월요일 UTC 자정). 시간봉은 10:05 체결 → 10:00:00Z.</li>
 *   <li><b>체결 0건 구간은 행 없음(sparse):</b> 10:05분에만 체결이 있고 10:06분이
 *       비었으면 10:06 봉 행은 만들지 않는다 — 직전 종가 잇기는 조회 계층의 일.
 *       상장 직후 체결 전에는 봉이 하나도 없어야 한다(가짜 봉 금지).</li>
 *   <li><b>UPSERT 재계산:</b> 10:05 봉이 이미 (O 1,000/H 1,010/L 990/C 990/V 10)으로
 *       저장된 뒤, 락 대기로 늦게 커밋된 executedAt 10:05:50Z 1,020pt 4주 체결이
 *       나타나면 다음 실행에서 같은 (player, MIN_1, 10:05) 행이
 *       H 1,020 / C 990(10:05:55가 여전히 마지막) / V 14로 <b>덮어써져야</b> 한다.
 *       INSERT-only면 UNIQUE(player_id, candle_interval, bucket_start) 충돌로 실패하거나
 *       낡은 봉이 영원히 남는다. 매 실행 최근 N개 구간 재집계.</li>
 *   <li><b>상위 봉 롤업:</b> 15분봉(10:00:00Z)은 틱이 아니라 그 구간의 1분봉 15개에서
 *       접는다 — 시가는 구간 내 첫 1분봉의 시가, 고가는 max(고가들), 저가는 min,
 *       종가는 마지막 1분봉의 종가, 거래량은 합. 일봉 대비 주봉도 동일.</li>
 *   <li><b>보관 정책(purgeExpiredCandles):</b> 삭제 쿼리 메서드가 아직 없다.
 *       Clock.fixed 2026-07-22T00:00:00Z 기준 — 1분봉은 전일(UTC) 이전
 *       (bucketStart &lt; 2026-07-21T00:00:00Z) 삭제, 15분봉은 7일 이전
 *       (&lt; 2026-07-15T00:00:00Z) 삭제, 1시간봉·일봉·주봉은 삭제 없음(영구).</li>
 * </ol>
 */
@Disabled("6단계: 거래 구간 조회와 캔들 집계·저장 구현 후 활성화")
class CandleAggregatorTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-07-22T10:07:00Z");

    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final PriceCandleRepository priceCandleRepository = mock(PriceCandleRepository.class);
    private final Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private final CandleAggregator aggregator =
            new CandleAggregator(tradeRepository, priceCandleRepository, clock);

    @Test
    @Disabled("거래 구간 조회와 캔들 UPSERT 계약을 추가해 실제 입출력을 관찰할 때 활성화")
    @DisplayName("체결이 한 건도 없으면 봉을 하나도 저장하지 않는다 (sparse) — 예외 없이 조용히 끝난다")
    void noTradesProducesNoCandles() {
        // given — 체결 조회 메서드가 미확정이라 Mockito 기본값(빈 목록/빈 Optional)에
        // 의존한다. 상장 직후처럼 체결이 전무한 상황과 같다.
        // 주의: UPSERT가 네이티브 쿼리 메서드로 구현되면 아래 save/saveAll verify는
        // 그 메서드에 대한 never() 검증으로 교체해야 한다.

        // when — 배치가 돌아도
        assertDoesNotThrow(aggregator::aggregateRecentBuckets);

        // then — 가짜 봉(0건 구간의 행)이 만들어지면 안 된다
        verify(priceCandleRepository, never()).save(any(PriceCandle.class));
        verify(priceCandleRepository, never()).saveAll(anyIterable());
    }
}
