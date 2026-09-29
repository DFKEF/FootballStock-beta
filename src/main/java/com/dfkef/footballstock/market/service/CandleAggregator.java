package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 봉 집계 잡 — {@code Trade}를 접어 {@code PriceCandle}을 만들고, 보관 정책을 집행한다.
 * <p>
 * 체결 경로와는 완전히 분리된 배치다. 체결마다 봉을 갱신하면 1분짜리 봉 행이
 * hot row가 되어, 종목별로 직렬화된 체결 경로에 락을 하나 더 얹게 된다.
 * <p>
 * <b>두 겹 구조</b> — 진행 중인 1분봉과 최근 닫힌 1분봉은 {@code LiveCandleAggregator}(메모리)가,
 * 확정 봉은 이 클래스가 DB에 만든다. 차트 조회({@code ChartQueryService})가 둘을 함께 돌려준다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CandleAggregator {

    /** 늦게 커밋된 체결을 다음 실행에서 반영하기 위해 다시 계산할 닫힌 봉 개수. */
    private static final int MINUTE_RECALCULATION_BUCKETS = 3;
    private static final int FIFTEEN_MINUTE_RECALCULATION_BUCKETS = 2;  // 매분 다시 계산할 닫힌 15분봉 수
    private static final int HOUR_RECALCULATION_BUCKETS = 2;  // 매분 다시 계산할 닫힌 1시간봉 수
    private static final int DAY_RECALCULATION_BUCKETS = 7;  // 매분 다시 계산할 닫힌 일봉 수
    private static final int WEEK_RECALCULATION_BUCKETS = 2;  // 매분 다시 계산할 닫힌 주봉 수

    private final TradeRepository tradeRepository;
    private final PriceCandleRepository priceCandleRepository;
    private final Clock clock;

    /*
        block 1
     */
    /**
     * 매분 실행 — 최근 닫힌 구간들을 다시 집계해 UPSERT한다.
     * <p>
     * 구현이 지켜야 할 불변식:
     * <ol>
     *   <li>INSERT가 아니라 <b>UPSERT</b> — 락 대기로 {@code executedAt}은 구간 안인데
     *       커밋은 구간 밖인 체결이 있다. 한 번 집계한 구간을 다시 안 보면 그 봉은
     *       영원히 틀린 채 남는다</li>
     *   <li>매 실행 <b>최근 N개 구간을 재집계</b> — 늦은 체결은 다음 실행에서 접히고,
     *       봉은 "몇 분 안에 맞아지는" 캐시가 된다</li>
     *   <li>체결 0건 구간은 행을 만들지 않는다(sparse) — 상장 직후 가짜 봉 금지.
     *       직전 종가 잇기와 상장가 기준선은 조회 계층의 일</li>
     *   <li>상위 봉(15분봉~주봉)은 틱이 아니라 하위 봉에서 롤업한다 —
     *       틱 재스캔은 1분봉을 만들 때 한 번뿐</li>
     *   <li>구간 배정 기준은 {@code executedAt}, 경계는 전부 UTC 고정
     *       (일봉 = UTC 자정, 주봉 = ISO 월요일 UTC 자정)</li>
     * </ol>
     * <p>
     * <b>흐름</b> — 굵기별 재집계 시작 시각 계산 → (봉 테이블이 비었으면 {@code backfillRecentBuckets}로 끝) →
     * 체결로 1분봉 → 1분봉으로 15분봉 → 15분봉으로 1시간봉 → 1시간봉으로 일봉 → 일봉으로 주봉.
     */
    @Scheduled(cron = "0 * * * * *", zone = "UTC")
    @Transactional
    public void aggregateRecentBuckets() {
        // 한 번의 집계가 같은 현재 시각을 기준으로 움직이도록 now를 고정한다.
        Instant now = clock.instant();
        Map<CandleInterval, Instant> recalculationStartMap = recalculationStartMap(now);

        // 저장된 봉이 하나도 없으면 상위 봉의 재료도 없으므로 최근 체결에서 전 굵기를 채운다.
        if (priceCandleRepository.count() == 0L) {
            backfillRecentBuckets(now, recalculationStartMap);
            return;
        }

        // 정본 Trade는 최근 1분봉을 만들 때만 읽는다.
        aggregateRecentMinuteBuckets(now, recalculationStartMap.get(CandleInterval.MIN_1));

        // 이미 저장한 하위 봉을 차례로 합쳐 15분봉부터 주봉까지 갱신한다.
        rollUpRecentBuckets(
                CandleInterval.MIN_1,
                CandleInterval.MIN_15,
                now,
                recalculationStartMap.get(CandleInterval.MIN_15));
        rollUpRecentBuckets(
                CandleInterval.MIN_15,
                CandleInterval.HOUR_1,
                now,
                recalculationStartMap.get(CandleInterval.HOUR_1));
        rollUpRecentBuckets(
                CandleInterval.HOUR_1,
                CandleInterval.DAY_1,
                now,
                recalculationStartMap.get(CandleInterval.DAY_1));
        rollUpRecentBuckets(
                CandleInterval.DAY_1,
                CandleInterval.WEEK_1,
                now,
                recalculationStartMap.get(CandleInterval.WEEK_1));
        log.debug("Recent candle aggregation completed. aggregatedAt={}", now);
    }

    /**
     * 매일 UTC 자정 실행 — 보관 정책 집행.
     * <p>
     * 1분봉은 전일(UTC) 이전, 15분봉은 7일 이전을 지운다. 1시간봉부터는 영구 보관.
     * 지워도 정본 {@code Trade}에서 재생성 가능하므로 데이터 손실이 아니라
     * "과거를 어느 굵기로 보여줄 것인가"라는 기능 범위 결정이다 (DOMAIN-MODEL-MAP §2 D).
     */
    @Scheduled(cron = "0 0 0 * * *", zone = "UTC")
    @Transactional
    public void purgeExpiredCandles() {
        // 삭제 경계가 서버 시간대에 흔들리지 않도록 오늘의 UTC 자정을 기준으로 잡는다.
        Instant todayStart = bucketStart(clock.instant(), CandleInterval.DAY_1);

        // 짧은 봉만 보관 기간을 적용하고 1시간봉 이상의 장기 봉은 남긴다.
        priceCandleRepository.deleteOlderThan(
                CandleInterval.MIN_1,
                todayStart.minus(CandleInterval.DAY_1.length()));
        priceCandleRepository.deleteOlderThan(
                CandleInterval.MIN_15,
                todayStart.minus(CandleInterval.DAY_1.length().multipliedBy(7)));
        log.info("Expired short candles purged. retentionBase={}", todayStart);
    }

    /*
        block 2
     */

    /**
     * 캔들 테이블이 비어 있는 최초 실행에서 최근 체결로 모든 굵기의 확정 봉을 채운다.
     * <p>
     * 평소에는 상위 봉을 하위 봉에서 만들지만, 최초 실행에는 하위 봉 자체가 없다.
     * 그래서 가장 넓은 재집계 구간의 체결을 한 번 읽고 각 굵기에 맞게 각각 접는다.
     *
     * @param now 이번 집계가 사용하는 고정 현재 시각
     * @param recalculationStartMap 봉 굵기별 재집계 시작 시각
     */
    private void backfillRecentBuckets(
            Instant now,
            Map<CandleInterval, Instant> recalculationStartMap
    ) {
        // 모든 봉을 만들 수 있도록 가장 오래된 재집계 시작 시각부터 체결을 읽는다.
        Instant earliestStart = recalculationStartMap.values().stream()
                .min(Instant::compareTo)
                .orElseThrow();
        List<Trade> tradeList =
                tradeRepository
                        .findByExecutedAtGreaterThanEqualAndExecutedAtLessThanOrderByExecutedAtAscIdAsc(
                                earliestStart,
                                now);

        // 같은 체결 목록을 굵기별 시간 칸에 배정해 최초 봉 값을 만든다.
        Map<CandleKey, CandleValues> candleMap = new LinkedHashMap<>();
        for (CandleInterval interval : CandleInterval.values()) {
            Instant intervalStart = recalculationStartMap.get(interval);
            Instant currentBucketStart = bucketStart(now, interval);
            aggregateInterval(tradeList, interval, intervalStart, currentBucketStart, candleMap);
        }

        // 체결이 있었던 시간 칸만 저장해 빈 구간의 가짜 봉 생성을 막는다.
        candleMap.forEach(this::upsert);
        log.info("Initial candle backfill completed. tradeCount={}, candleCount={}",
                tradeList.size(), candleMap.size());
    }

    /**
     * 최근 체결을 1분 단위 시간 칸으로 묶어 확정 1분봉을 다시 계산한다.
     *
     * @param now 이번 집계가 사용하는 고정 현재 시각
     * @param intervalStart 다시 계산할 첫 1분봉의 시작 시각
     */
    private void aggregateRecentMinuteBuckets(Instant now, Instant intervalStart) {
        // 늦게 커밋된 체결까지 다시 접기 위해 최근 몇 개 구간을 함께 조회한다.
        List<Trade> tradeList =
                tradeRepository
                        .findByExecutedAtGreaterThanEqualAndExecutedAtLessThanOrderByExecutedAtAscIdAsc(
                                intervalStart,
                                now);

        // 아직 끝나지 않은 현재 1분 구간은 제외하고 닫힌 구간만 봉 값으로 만든다.
        Map<CandleKey, CandleValues> candleMap = new LinkedHashMap<>();
        aggregateInterval(
                tradeList,
                CandleInterval.MIN_1,
                intervalStart,
                bucketStart(now, CandleInterval.MIN_1),
                candleMap);

        // 기존 1분봉이 있으면 같은 고유키의 값을 새 계산 결과로 덮어쓴다.
        candleMap.forEach(this::upsert);
    }

    /**
     * 저장된 하위 봉 여러 개를 합쳐 한 단계 큰 확정 봉을 다시 계산한다.
     * <p>
     * 예를 들어 1분봉 15개를 {@code MIN_15} 한 개로, 일봉 7개를
     * {@code WEEK_1} 한 개로 합친다. 정본 체결을 상위 봉마다 반복 조회하지 않는다.
     *
     * @param sourceInterval 읽어올 하위 봉 굵기
     * @param targetInterval 새로 만들 상위 봉 굵기
     * @param now 이번 집계가 사용하는 고정 현재 시각
     * @param targetStart 다시 계산할 첫 상위 봉의 시작 시각
     */
    private void rollUpRecentBuckets(
            CandleInterval sourceInterval,
            CandleInterval targetInterval,
            Instant now,
            Instant targetStart
    ) {
        // 진행 중인 상위 봉을 제외하기 위해 현재 상위 구간의 시작 직전까지만 조회한다.
        Instant currentTargetStart = bucketStart(now, targetInterval);
        List<PriceCandle> sourceCandleList = priceCandleRepository
                .findByIntervalAndBucketStartGreaterThanEqualAndBucketStartLessThanOrderByBucketStartAscIdAsc(
                        sourceInterval,
                        targetStart,
                        currentTargetStart);

        // 선수와 상위 시간 칸이 같은 하위 봉들을 하나의 봉 값으로 합친다.
        Map<CandleKey, CandleValues> candleMap = new LinkedHashMap<>();

        for (PriceCandle sourceCandle : sourceCandleList) {
            CandleKey key = new CandleKey(
                    sourceCandle.getPlayerId(),
                    targetInterval,
                    bucketStart(sourceCandle.getBucketStart(), targetInterval));
            candleMap.computeIfAbsent(key, ignored -> new CandleValues(sourceCandle))
                    .add(sourceCandle);
        }

        // 이미 계산된 상위 봉도 다시 계산한 값으로 덮어쓴다.
        candleMap.forEach(this::upsert);
    }

    /**
     * 봉 굵기마다 이번 실행에서 다시 계산할 첫 시간 칸의 시작 시각을 구한다.
     *
     * @param now 이번 집계가 사용하는 고정 현재 시각
     * @return 봉 굵기를 재집계 시작 시각에 연결한 맵
     */
    private Map<CandleInterval, Instant> recalculationStartMap(Instant now) {
        // 진행 중인 현재 봉의 시작점에서 굵기별 재계산 개수만큼 과거로 이동한다.
        Map<CandleInterval, Instant> startMap = new EnumMap<>(CandleInterval.class);
        startMap.put(
                CandleInterval.MIN_1,
                precedingBucketStart(now, CandleInterval.MIN_1, MINUTE_RECALCULATION_BUCKETS));
        startMap.put(
                CandleInterval.MIN_15,
                precedingBucketStart(
                        now,
                        CandleInterval.MIN_15,
                        FIFTEEN_MINUTE_RECALCULATION_BUCKETS));
        startMap.put(
                CandleInterval.HOUR_1,
                precedingBucketStart(now, CandleInterval.HOUR_1, HOUR_RECALCULATION_BUCKETS));
        startMap.put(
                CandleInterval.DAY_1,
                precedingBucketStart(now, CandleInterval.DAY_1, DAY_RECALCULATION_BUCKETS));
        startMap.put(
                CandleInterval.WEEK_1,
                precedingBucketStart(now, CandleInterval.WEEK_1, WEEK_RECALCULATION_BUCKETS));
        return startMap;
    }

    /*
        block 3
     */

    /**
     * 현재 봉 시작점에서 지정한 봉 개수만큼 앞선 시작 시각을 구한다.
     *
     * @param now 기준 시각
     * @param interval 봉 하나의 굵기
     * @param bucketCount 과거로 이동할 봉 개수
     * @return 재집계를 시작할 봉의 시작 시각
     */
    private Instant precedingBucketStart(
            Instant now,
            CandleInterval interval,
            int bucketCount
    ) {
        return bucketStart(now, interval).minus(interval.length().multipliedBy(bucketCount));
    }

    /**
     * 체결을 선수·봉 굵기·시간 칸별로 나눠 봉의 가격과 거래량에 반영한다.
     *
     * @param tradeList 체결 시각과 ID 오름차순의 체결 목록
     * @param interval 만들 봉의 굵기
     * @param intervalStart 포함할 첫 시간 칸의 시작 시각
     * @param currentBucketStart 제외할 현재 시간 칸의 시작 시각
     * @param candleMap 계산 중인 봉 누적값
     */
    private void aggregateInterval(
            List<Trade> tradeList,
            CandleInterval interval,
            Instant intervalStart,
            Instant currentBucketStart,
            Map<CandleKey, CandleValues> candleMap
    ) {
        for (Trade trade : tradeList) {
            // 재집계 범위 밖이거나 아직 끝나지 않은 현재 구간의 체결은 사용하지 않는다.
            if (trade.getExecutedAt().isBefore(intervalStart)
                    || !trade.getExecutedAt().isBefore(currentBucketStart)) {
                continue;
            }

            // 같은 선수·굵기·시작 시각의 체결을 하나의 봉 값에 순서대로 누적한다.
            CandleKey key = new CandleKey(
                    trade.getPlayerId(),
                    interval,
                    bucketStart(trade.getExecutedAt(), interval));
            candleMap.computeIfAbsent(key, ignored -> new CandleValues(trade))
                    .add(trade);
        }
    }

    /**
     * 시각 하나를 해당 봉이 담당하는 UTC 시간 칸의 시작 시각으로 내린다.
     *
     * @param instant 시간 칸을 찾을 시각
     * @param interval 봉 굵기
     * @return 해당 시각이 들어가는 봉의 시작 시각
     */
    private Instant bucketStart(Instant instant, CandleInterval interval) {
        // 주봉만 ISO 기준인 월요일 UTC 자정에 맞춰야 한다.
        if (interval == CandleInterval.WEEK_1) {
            return instant.atZone(ZoneOffset.UTC)
                    .toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(ZoneOffset.UTC)
                    .toInstant();
        }

        // 나머지 봉은 UTC epoch 기준으로 봉 길이의 배수에 맞춰 내린다.
        long bucketLengthSeconds = interval.length().toSeconds();
        long bucketEpochSecond = Math.floorDiv(
                instant.getEpochSecond(),
                bucketLengthSeconds) * bucketLengthSeconds;
        return Instant.ofEpochSecond(bucketEpochSecond);
    }

    /**
     * 계산한 봉을 저장하고 같은 고유키의 기존 봉이 있으면 값을 덮어쓴다.
     *
     * @param key 선수·굵기·시작 시각으로 이루어진 봉 고유키
     * @param candleValues 저장할 시가·고가·저가·종가·거래량
     */
    private void upsert(CandleKey key, CandleValues candleValues) {
        priceCandleRepository.upsert(
                key.playerId(),
                key.interval().name(),
                key.bucketStart(),
                candleValues.openPrice,
                candleValues.highPrice,
                candleValues.lowPrice,
                candleValues.closePrice,
                candleValues.volume);
    }

    /** 계산 중인 봉을 선수·굵기·UTC 시작 시각으로 구분하는 키. */
    private record CandleKey(
            long playerId,
            CandleInterval interval,
            Instant bucketStart
    ) {
    }

    /**
     * 시간순 체결이나 하위 봉을 한 개의 시가·고가·저가·종가·거래량으로 접는 누적값.
     */
    private static final class CandleValues {

        private final long openPrice;
        private long highPrice;
        private long lowPrice;
        private long closePrice;
        private long volume;

        /** 첫 체결 가격으로 시가와 초기 고가·저가를 고정한다. 종가·거래량은 호출부가 곧바로 {@link #add(Trade)}로 채운다. */
        private CandleValues(Trade firstTrade) {
            this.openPrice = firstTrade.getPrice();
            this.highPrice = firstTrade.getPrice();
            this.lowPrice = firstTrade.getPrice();
        }

        /** 첫 하위 봉의 시가와 초기 고가·저가로 상위 봉 계산을 시작한다. 종가·거래량은 호출부가 곧바로 {@link #add(PriceCandle)}로 채운다. */
        private CandleValues(PriceCandle firstCandle) {
            this.openPrice = firstCandle.getOpenPrice();
            this.highPrice = firstCandle.getHighPrice();
            this.lowPrice = firstCandle.getLowPrice();
        }

        /** 시간순 체결 하나를 고가·저가·종가·거래량에 누적한다. */
        private void add(Trade trade) {
            highPrice = Math.max(highPrice, trade.getPrice());
            lowPrice = Math.min(lowPrice, trade.getPrice());
            closePrice = trade.getPrice();
            volume += trade.getQuantity();
        }

        /** 시간순 하위 봉 하나를 상위 봉의 고가·저가·종가·거래량에 누적한다. */
        private void add(PriceCandle candle) {
            highPrice = Math.max(highPrice, candle.getHighPrice());
            lowPrice = Math.min(lowPrice, candle.getLowPrice());
            closePrice = candle.getClosePrice();
            volume += candle.getVolume();
        }
    }
}
