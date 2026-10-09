package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 봉({@link PriceCandle}) 저장소. 쓰기는 {@code CandleAggregator}만 한다({@link #upsert}·{@link #deleteOlderThan}). */
public interface PriceCandleRepository extends JpaRepository<PriceCandle, Long> {

    /** 차트 조회 — UNIQUE(player_id, candle_interval, bucket_start) 인덱스를 그대로 탄다. 양 끝 시각을 포함한다. 호출: {@code ChartQueryService.getChart}. */
    List<PriceCandle> findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
            Long playerId, CandleInterval interval, Instant from, Instant to);

    /** 한 굵기의 봉을 {@code [from, to)} 구간에서 시간·ID 순으로 읽는다. 호출: {@code CandleAggregator.rollUpRecentBuckets}(하위 봉을 모아 상위 봉으로 합칠 때). */
    List<PriceCandle> findByIntervalAndBucketStartGreaterThanEqualAndBucketStartLessThanOrderByBucketStartAscIdAsc(
            CandleInterval interval,
            Instant from,
            Instant to);

    /** 선수별로 가장 최근에 확정된 일봉의 종가를 한 번에 조회한다. 일봉이 없는 선수는 결과에 없다. 호출: {@code PlayerService}(전일 종가). */
    @Query(value = """
            SELECT candle.player_id AS playerId,
                   candle.close_price AS closePrice
            FROM price_candle AS candle
            WHERE candle.player_id IN (:playerIdList)
              AND candle.candle_interval = 'DAY_1'
              AND candle.bucket_start = (
                    SELECT MAX(previous.bucket_start)
                    FROM price_candle AS previous
                    WHERE previous.player_id = candle.player_id
                      AND previous.candle_interval = 'DAY_1'
              )
            """, nativeQuery = true)
    List<PreviousClose> findLatestDailyCloseByPlayerIdIn(
            @Param("playerIdList") List<Long> playerIdList);

    /** 여러 선수의 최근 확정 일봉을 선수별 지정 개수만큼 오래된 순서로 조회한다. */
    @Query(value = """
            SELECT ranked.player_id AS playerId,
                   ranked.close_price AS closePrice
            FROM (
                SELECT candle.player_id,
                       candle.close_price,
                       candle.bucket_start,
                       candle.id,
                       ROW_NUMBER() OVER (
                           PARTITION BY candle.player_id
                           ORDER BY candle.bucket_start DESC, candle.id DESC
                       ) AS row_num
                FROM price_candle AS candle
                WHERE candle.player_id IN (:playerIdList)
                  AND candle.candle_interval = 'DAY_1'
            ) AS ranked
            WHERE ranked.row_num <= :pointCount
            ORDER BY ranked.player_id, ranked.bucket_start, ranked.id
            """, nativeQuery = true)
    List<SparklineClose> findRecentDailyCloseByPlayerIdIn(
            @Param("playerIdList") List<Long> playerIdList,
            @Param("pointCount") int pointCount);

    /**
     * 다시 계산한 봉의 시가·고가·저가·종가·거래량을 저장하고,
     * 같은 선수·봉 굵기·시작 시각의 행은 덮어쓴다.
     * <p>
     * <b>호출하는 곳</b> — {@code CandleAggregator}의 모든 봉 저장(MySQL {@code ON DUPLICATE KEY UPDATE}라 늦은 체결을 반영한 재계산이 같은 행을 덮는다).
     */
    @Modifying
    @Query(value = """
        INSERT INTO price_candle
            (player_id, candle_interval, bucket_start,
             open_price, high_price, low_price, close_price, volume)
        VALUES
            (:playerId, :candleInterval, :bucketStart,
             :openPrice, :highPrice, :lowPrice, :closePrice, :volume)
        ON DUPLICATE KEY UPDATE
            open_price = VALUES(open_price),
            high_price = VALUES(high_price),
            low_price = VALUES(low_price),
            close_price = VALUES(close_price),
            volume = VALUES(volume)
        """, nativeQuery = true)
    void upsert(
            @Param("playerId") long playerId,
            @Param("candleInterval") String candleInterval,
            @Param("bucketStart") Instant bucketStart,
            @Param("openPrice") long openPrice,
            @Param("highPrice") long highPrice,
            @Param("lowPrice") long lowPrice,
            @Param("closePrice") long closePrice,
            @Param("volume") long volume);

    /** 지정한 봉 굵기에서 보관 경계보다 오래된 행만 삭제한다. 호출: {@code CandleAggregator.purgeExpiredCandles}(1분봉·15분봉). */
    @Modifying
    @Query("""
        DELETE FROM PriceCandle candle
        WHERE candle.interval = :interval
          AND candle.bucketStart < :cutoff
        """)
    void deleteOlderThan(
            @Param("interval") CandleInterval interval,
            @Param("cutoff") Instant cutoff);

    /** {@link PriceCandleRepository#findLatestDailyCloseByPlayerIdIn}의 한 행 — 선수 ID와 가장 최근 확정 일봉 종가(pt). */
    interface PreviousClose {
        Long getPlayerId();

        Long getClosePrice();
    }

    /** 최근 일봉 묶음의 선수 ID와 종가 한 점. */
    interface SparklineClose {
        Long getPlayerId();

        Long getClosePrice();
    }
}
