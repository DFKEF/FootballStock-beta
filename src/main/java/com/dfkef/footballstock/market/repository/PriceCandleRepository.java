package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PriceCandleRepository extends JpaRepository<PriceCandle, Long> {

    /** 차트 조회 — UNIQUE(player_id, candle_interval, bucket_start) 인덱스를 그대로 탄다 */
    List<PriceCandle> findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
            Long playerId, CandleInterval interval, Instant from, Instant to);

    // TODO 6단계 차트: 재집계 UPSERT(native ON DUPLICATE KEY UPDATE), 보관 정책 삭제 쿼리
}
