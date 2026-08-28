package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PriceCandleRepository extends JpaRepository<PriceCandle, Long> {

    /** 차트 조회 — UNIQUE(player_id, candle_interval, bucket_start) 인덱스를 그대로 탄다 */
    List<PriceCandle> findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
            Long playerId, CandleInterval interval, Instant from, Instant to);

    List<PriceCandle> findByIntervalAndBucketStartGreaterThanEqualAndBucketStartLessThanOrderByBucketStartAscIdAsc(
            CandleInterval interval,
            Instant from,
            Instant to);

    /** 선수별로 가장 최근에 확정된 일봉의 종가를 한 번에 조회한다. */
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

    /**
     * 다시 계산한 봉의 시가·고가·저가·종가·거래량을 저장하고,
     * 같은 선수·봉 굵기·시작 시각의 행은 덮어쓴다.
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

    /** 지정한 봉 굵기에서 보관 경계보다 오래된 행만 삭제한다. */
    @Modifying
    @Query("""
        DELETE FROM PriceCandle candle
        WHERE candle.interval = :interval
          AND candle.bucketStart < :cutoff
        """)
    void deleteOlderThan(
            @Param("interval") CandleInterval interval,
            @Param("cutoff") Instant cutoff);

    interface PreviousClose {
        Long getPlayerId();

        Long getClosePrice();
    }
}
