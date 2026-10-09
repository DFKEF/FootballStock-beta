package com.dfkef.footballstock.market.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@ActiveProfiles("test")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PriceCandleRepositoryTest {

    private static final long PLAYER_ID = 1L;
    private static final Instant BASE_TIME = Instant.parse("2026-07-22T00:00:00Z");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PriceCandleRepository priceCandleRepository;

    @BeforeEach
    void setUp() {
        insertPlayer(PLAYER_ID, "player-1");
        insertPlayer(2L, "player-2");
    }

    @Test
    @DisplayName("선수·봉 굵기·기간이 모두 맞는 봉만 bucketStart 오름차순으로 반환한다")
    void findsCandlesForPlayerIntervalAndRangeInAscendingOrder() {
        // given — 조회 조건 밖의 선수와 봉 굵기도 함께 저장한다.
        insertCandle(PLAYER_ID, CandleInterval.MIN_1, "2026-07-22T10:02:00Z", 1_020L);
        insertCandle(PLAYER_ID, CandleInterval.MIN_1, "2026-07-22T10:00:00Z", 1_000L);
        insertCandle(PLAYER_ID, CandleInterval.MIN_1, "2026-07-22T10:01:00Z", 1_010L);
        insertCandle(PLAYER_ID, CandleInterval.HOUR_1, "2026-07-22T10:00:00Z", 2_000L);
        insertCandle(2L, CandleInterval.MIN_1, "2026-07-22T10:01:00Z", 3_000L);

        // when — 10:00:30Z부터 10:02:00Z까지의 1분봉을 조회한다.
        List<PriceCandle> candleList = priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        PLAYER_ID,
                        CandleInterval.MIN_1,
                        Instant.parse("2026-07-22T10:00:30Z"),
                        Instant.parse("2026-07-22T10:02:00Z")
                );

        // then — 조건에 맞는 두 봉만 시간순으로 반환한다.
        assertEquals(2, candleList.size());
        assertEquals(Instant.parse("2026-07-22T10:01:00Z"), candleList.get(0).getBucketStart());
        assertEquals(1_010L, candleList.get(0).getClosePrice());
        assertEquals(Instant.parse("2026-07-22T10:02:00Z"), candleList.get(1).getBucketStart());
        assertEquals(1_020L, candleList.get(1).getClosePrice());
    }

    @Test
    @DisplayName("조회 기간에 봉이 없으면 null 대신 빈 목록을 반환한다")
    void returnsEmptyListWhenRangeHasNoCandles() {
        // given — 요청 기간보다 앞선 봉만 저장한다.
        insertCandle(PLAYER_ID, CandleInterval.MIN_1, "2026-07-22T10:00:00Z", 1_000L);

        // when — 봉이 없는 기간을 조회한다.
        List<PriceCandle> candleList = priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        PLAYER_ID,
                        CandleInterval.MIN_1,
                        Instant.parse("2026-07-22T11:00:00Z"),
                        Instant.parse("2026-07-22T12:00:00Z")
                );

        // then — 조회 결과는 빈 목록이다.
        assertEquals(List.of(), candleList);
    }

    @Test
    @DisplayName("여러 선수의 최근 일봉을 선수별 개수 제한 후 시간순으로 반환한다")
    void findsRecentDailyClosesPerPlayer() {
        for (int day = 0; day < 4; day++) {
            insertCandle(
                    PLAYER_ID,
                    CandleInterval.DAY_1,
                    BASE_TIME.plusSeconds(day * 86_400L).toString(),
                    1_000L + day);
        }
        insertCandle(2L, CandleInterval.DAY_1, BASE_TIME.toString(), 2_000L);

        List<PriceCandleRepository.SparklineClose> result = priceCandleRepository
                .findRecentDailyCloseByPlayerIdIn(List.of(PLAYER_ID, 2L), 3);

        assertEquals(List.of(1_001L, 1_002L, 1_003L, 2_000L), result.stream()
                .map(PriceCandleRepository.SparklineClose::getClosePrice)
                .toList());
    }

    private void insertPlayer(long playerId, String name) {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, name, team, position, market_value_eur_k, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit,
                     bot_intensity, status, listed_at)
                VALUES (?, ?, 'team', 'FW', 100000, 1000,
                        10000, 1000, 10, 'HIGH', 'LISTED', ?)
                """,
                playerId,
                name,
                utcTimestamp(BASE_TIME)
        );
    }

    private void insertCandle(
            long playerId,
            CandleInterval interval,
            String bucketStart,
            long closePrice
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO price_candle
                    (player_id, candle_interval, bucket_start,
                     open_price, high_price, low_price, close_price, volume)
                VALUES (?, ?, ?, ?, ?, ?, ?, 10)
                """,
                playerId,
                interval.name(),
                utcTimestamp(Instant.parse(bucketStart)),
                closePrice,
                closePrice,
                closePrice,
                closePrice
        );
    }

    private Timestamp utcTimestamp(Instant instant) {
        return Timestamp.valueOf(LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
    }
}
