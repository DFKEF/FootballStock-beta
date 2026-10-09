package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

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
import org.springframework.context.annotation.Import;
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
@Import({ChartQueryService.class, LiveCandleAggregator.class})
class ChartQueryServiceTest {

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
    private ChartQueryService chartQueryService;

    @BeforeEach
    void setUp() {
        insertPlayer(PLAYER_ID, "player-1");
        insertPlayer(2L, "player-2");
    }

    @Test
    @DisplayName("선수·봉 굵기·기간에 맞는 OHLCV를 시간순 DTO로 반환한다")
    void returnsOrderedCandleDtosForRequestedChartRange() throws ReflectiveOperationException {
        // given — 조회 조건 밖의 선수와 봉 굵기도 함께 저장한다.
        insertCandle(PLAYER_ID, CandleInterval.MIN_1, "2026-07-22T10:02:00Z", 1_020L);
        insertCandle(PLAYER_ID, CandleInterval.MIN_1, "2026-07-22T10:00:00Z", 1_000L);
        insertCandle(PLAYER_ID, CandleInterval.HOUR_1, "2026-07-22T10:00:00Z", 2_000L);
        insertCandle(2L, CandleInterval.MIN_1, "2026-07-22T10:01:00Z", 3_000L);
        // when — 선수의 1분봉 차트를 기간으로 조회한다.
        List<?> candleList = chartQueryService.getChart(
                PLAYER_ID,
                CandleInterval.MIN_1,
                Instant.parse("2026-07-22T10:00:00Z"),
                Instant.parse("2026-07-22T10:02:00Z")
        ).closedCandles();

        // then — 엔티티를 노출하지 않고 OHLCV DTO를 시간순으로 반환한다.
        assertEquals(2, candleList.size());
        assertFalse(candleList.get(0) instanceof PriceCandle);
        assertEquals(Instant.parse("2026-07-22T10:00:00Z"),
                readProperty(candleList.get(0), "bucketStart"));
        assertEquals(1_000L, readProperty(candleList.get(0), "openPrice"));
        assertEquals(1_000L, readProperty(candleList.get(0), "highPrice"));
        assertEquals(1_000L, readProperty(candleList.get(0), "lowPrice"));
        assertEquals(1_000L, readProperty(candleList.get(0), "closePrice"));
        assertEquals(10L, readProperty(candleList.get(0), "volume"));
        assertEquals(Instant.parse("2026-07-22T10:02:00Z"),
                readProperty(candleList.get(1), "bucketStart"));
    }

    @Test
    @DisplayName("조회 기간에 확정 봉이 없으면 가짜 봉 대신 빈 목록을 반환한다")
    void returnsEmptyListWhenNoClosedCandlesExist() throws ReflectiveOperationException {
        // given — 저장된 확정 봉이 없다.
        // when — 차트 기간을 조회한다.
        List<?> candleList = chartQueryService.getChart(
                PLAYER_ID,
                CandleInterval.MIN_1,
                Instant.parse("2026-07-22T10:00:00Z"),
                Instant.parse("2026-07-22T11:00:00Z")
        ).closedCandles();

        // then — 합성 봉을 만들지 않고 빈 목록을 반환한다.
        assertEquals(List.of(), candleList);
    }

    private Object readProperty(Object target, String property) throws ReflectiveOperationException {
        try {
            return target.getClass().getMethod(property).invoke(target);
        } catch (NoSuchMethodException ignored) {
            String getter = "get" + Character.toUpperCase(property.charAt(0)) + property.substring(1);
            return target.getClass().getMethod(getter).invoke(target);
        }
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
