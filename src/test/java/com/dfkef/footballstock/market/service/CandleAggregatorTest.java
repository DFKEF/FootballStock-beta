package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.PriceCandle;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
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
@Import({CandleAggregator.class, CandleAggregatorTest.TestClockConfig.class})
class CandleAggregatorTest {

    private static final long PLAYER_ID = 1L;
    private static final Instant MINUTE_AGGREGATION_TIME =
            Instant.parse("2026-07-22T10:07:00Z");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private CandleAggregator candleAggregator;

    @Autowired
    private PriceCandleRepository priceCandleRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        clock.setInstant(MINUTE_AGGREGATION_TIME);
        insertMember(1L, "buyer");
        insertMember(2L, "seller");
        insertPlayer();
        insertOrder(1L, 1L, "BUY");
        insertOrder(2L, 2L, "SELL");
    }

    @Test
    @DisplayName("닫힌 1분 구간의 체결을 executedAt 순서로 접어 OHLCV 봉을 저장한다")
    void aggregatesClosedMinuteBucketIntoOhlcv() {
        // given — 같은 분의 체결 세 건과 다음 분 경계 체결 한 건을 저장한다.
        insertTrade(1L, 1_000L, 5L, "2026-07-22T10:05:10Z");
        insertTrade(2L, 1_010L, 3L, "2026-07-22T10:05:40Z");
        insertTrade(3L, 990L, 2L, "2026-07-22T10:05:55Z");
        insertTrade(4L, 1_020L, 1L, "2026-07-22T10:06:00Z");

        // when — 닫힌 구간을 집계한다.
        candleAggregator.aggregateRecentBuckets();

        // then — 10:05 봉은 경계 직전의 세 체결만 접은 값이다.
        PriceCandle candle = findCandle(
                CandleInterval.MIN_1,
                Instant.parse("2026-07-22T10:05:00Z")
        );
        assertEquals(1_000L, candle.getOpenPrice());
        assertEquals(1_010L, candle.getHighPrice());
        assertEquals(990L, candle.getLowPrice());
        assertEquals(990L, candle.getClosePrice());
        assertEquals(10L, candle.getVolume());
    }

    @Test
    @DisplayName("늦게 커밋된 체결이 생기면 같은 봉을 INSERT하지 않고 다시 계산해 덮어쓴다")
    void reaggregatesExistingBucketWithLateTrade() {
        // given — 먼저 저장된 봉에 늦게 커밋된 같은 구간 체결이 추가된다.
        insertTrade(1L, 1_000L, 5L, "2026-07-22T10:05:10Z");
        insertTrade(2L, 1_010L, 3L, "2026-07-22T10:05:40Z");
        insertTrade(3L, 990L, 2L, "2026-07-22T10:05:55Z");
        candleAggregator.aggregateRecentBuckets();

        insertTrade(4L, 1_020L, 4L, "2026-07-22T10:05:50Z");

        // when — 최근 구간을 다시 집계한다.
        candleAggregator.aggregateRecentBuckets();

        // then — 행은 하나이며 고가와 거래량만 새 체결을 반영한다.
        List<PriceCandle> candleList = priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        PLAYER_ID,
                        CandleInterval.MIN_1,
                        Instant.parse("2026-07-22T10:05:00Z"),
                        Instant.parse("2026-07-22T10:05:00Z")
                );
        assertEquals(1, candleList.size());
        assertEquals(1_020L, candleList.get(0).getHighPrice());
        assertEquals(990L, candleList.get(0).getClosePrice());
        assertEquals(14L, candleList.get(0).getVolume());
    }

    @Test
    @DisplayName("체결이 없는 구간에는 가짜 봉을 만들지 않는다")
    void leavesEmptyBucketsSparse() {
        // when — 체결 없이 집계를 실행한다.
        candleAggregator.aggregateRecentBuckets();

        // then — 빈 구간 행은 저장하지 않는다.
        assertEquals(0L, priceCandleRepository.count());
    }

    @Test
    @DisplayName("일봉은 UTC 자정, 주봉은 ISO 월요일 UTC 자정을 구간 시작으로 사용한다")
    void usesUtcDayAndIsoWeekBoundaries() {
        // given — 일요일 마지막 체결과 월요일 첫 체결의 가격·수량을 다르게 둔다.
        insertTrade(1L, 1_000L, 2L, "2026-07-26T23:59:58Z");
        insertTrade(2L, 900L, 3L, "2026-07-26T23:59:59Z");
        insertTrade(3L, 1_200L, 5L, "2026-07-27T00:00:00Z");
        insertTrade(4L, 1_300L, 7L, "2026-07-27T00:00:01Z");

        // when — 두 일봉을 먼저 확정하고 다음 주가 시작되면 두 주봉을 확정한다.
        clock.setInstant(Instant.parse("2026-07-28T00:01:00Z"));
        candleAggregator.aggregateRecentBuckets();
        clock.setInstant(Instant.parse("2026-08-03T00:01:00Z"));
        candleAggregator.aggregateRecentBuckets();

        // then — UTC 자정과 ISO 월요일 경계 양쪽을 서로 섞지 않는다.
        List<PriceCandle> days = findCandles(
                CandleInterval.DAY_1, "2026-07-20T00:00:00Z", "2026-08-03T00:00:00Z");
        List<PriceCandle> weeks = findCandles(
                CandleInterval.WEEK_1, "2026-07-20T00:00:00Z", "2026-08-03T00:00:00Z");
        assertEquals(2, days.size());
        assertEquals(2, weeks.size());
        assertCandle(days.get(0), "2026-07-26T00:00:00Z", 1_000L, 1_000L, 900L, 900L, 5L);
        assertCandle(days.get(1), "2026-07-27T00:00:00Z", 1_200L, 1_300L, 1_200L, 1_300L, 12L);
        assertCandle(weeks.get(0), "2026-07-20T00:00:00Z", 1_000L, 1_000L, 900L, 900L, 5L);
        assertCandle(weeks.get(1), "2026-07-27T00:00:00Z", 1_200L, 1_300L, 1_200L, 1_300L, 12L);
    }

    @Test
    @DisplayName("1분봉은 전일 이전, 15분봉은 7일 이전만 지우고 긴 봉은 보관한다")
    void purgesOnlyExpiredShortCandles() {
        // given — 삭제 경계의 앞뒤와 영구 보관 봉을 함께 저장한다.
        clock.setInstant(Instant.parse("2026-07-22T00:00:00Z"));
        insertCandle(CandleInterval.MIN_1, "2026-07-20T23:59:59Z");
        insertCandle(CandleInterval.MIN_1, "2026-07-21T00:00:00Z");
        insertCandle(CandleInterval.MIN_15, "2026-07-14T23:59:59Z");
        insertCandle(CandleInterval.MIN_15, "2026-07-15T00:00:00Z");
        insertCandle(CandleInterval.HOUR_1, "2025-01-01T00:00:00Z");
        insertCandle(CandleInterval.DAY_1, "2025-01-01T00:00:00Z");
        insertCandle(CandleInterval.WEEK_1, "2025-01-06T00:00:00Z");

        // when — 보관 정책을 집행한다.
        candleAggregator.purgeExpiredCandles();

        // then — 경계보다 오래된 짧은 봉 두 개만 삭제한다.
        assertEquals(5L, priceCandleRepository.count());
        assertEquals(0, findCandles(
                CandleInterval.MIN_1,
                "2026-07-20T23:59:59Z",
                "2026-07-20T23:59:59Z"
        ).size());
        assertEquals(0, findCandles(
                CandleInterval.MIN_15,
                "2026-07-14T23:59:59Z",
                "2026-07-14T23:59:59Z"
        ).size());
    }

    private void assertCandle(PriceCandle candle, String bucketStart,
            long open, long high, long low, long close, long volume) {
        assertEquals(Instant.parse(bucketStart), candle.getBucketStart());
        assertEquals(open, candle.getOpenPrice());
        assertEquals(high, candle.getHighPrice());
        assertEquals(low, candle.getLowPrice());
        assertEquals(close, candle.getClosePrice());
        assertEquals(volume, candle.getVolume());
    }

    private PriceCandle findCandle(CandleInterval interval, Instant bucketStart) {
        return priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        PLAYER_ID, interval, bucketStart, bucketStart)
                .stream()
                .findFirst()
                .orElseThrow();
    }

    private List<PriceCandle> findCandles(
            CandleInterval interval,
            String from,
            String to
    ) {
        return priceCandleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        PLAYER_ID,
                        interval,
                        Instant.parse(from),
                        Instant.parse(to)
                );
    }

    private void insertMember(long memberId, String name) {
        jdbcTemplate.update(
                """
                INSERT INTO member
                    (id, email, password_hash, nickname, role, created_at)
                VALUES (?, ?, 'hash', ?, 'USER', ?)
                """,
                memberId,
                name + "@test.local",
                name,
                utcTimestamp(MINUTE_AGGREGATION_TIME)
        );
    }

    private void insertPlayer() {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, name, team, position, market_value_eur_k, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit,
                     bot_intensity, status, listed_at)
                VALUES (?, 'player', 'team', 'FW', 100000, 1000,
                        10000, 1000, 10, 'HIGH', 'LISTED', ?)
                """,
                PLAYER_ID,
                utcTimestamp(MINUTE_AGGREGATION_TIME)
        );
    }

    private void insertOrder(long orderId, long memberId, String side) {
        jdbcTemplate.update(
                """
                INSERT INTO orders
                    (id, member_id, player_id, side, price, quantity,
                     remaining_quantity, status, fee_rate_snapshot_bp,
                     created_at, updated_at)
                VALUES (?, ?, ?, ?, 1000, 100, 100, 'NEW', 25, ?, ?)
                """,
                orderId,
                memberId,
                PLAYER_ID,
                side,
                utcTimestamp(MINUTE_AGGREGATION_TIME),
                utcTimestamp(MINUTE_AGGREGATION_TIME)
        );
    }

    private void insertTrade(long tradeId, long price, long quantity, String executedAt) {
        jdbcTemplate.update(
                """
                INSERT INTO trade
                    (id, player_id, buy_order_id, sell_order_id, price, quantity,
                     buyer_id, seller_id, seller_cost_basis_unit, executed_at)
                VALUES (?, ?, 1, 2, ?, ?, 1, 2, 0, ?)
                """,
                tradeId,
                PLAYER_ID,
                price,
                quantity,
                utcTimestamp(Instant.parse(executedAt))
        );
    }

    private void insertCandle(CandleInterval interval, String bucketStart) {
        jdbcTemplate.update(
                """
                INSERT INTO price_candle
                    (player_id, candle_interval, bucket_start,
                     open_price, high_price, low_price, close_price, volume)
                VALUES (?, ?, ?, 1000, 1010, 990, 1005, 10)
                """,
                PLAYER_ID,
                interval.name(),
                utcTimestamp(Instant.parse(bucketStart))
        );
    }

    private Timestamp utcTimestamp(Instant instant) {
        return Timestamp.valueOf(LocalDateTime.ofInstant(instant, ZoneOffset.UTC));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        @Bean
        static BeanFactoryPostProcessor disableScheduledInvocations() {
            return beanFactory -> {
                String name = org.springframework.scheduling.config.TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
                if (beanFactory instanceof BeanDefinitionRegistry registry && registry.containsBeanDefinition(name)) {
                    registry.removeBeanDefinition(name);
                }
            };
        }

        @Bean
        MutableClock clock() {
            return new MutableClock(MINUTE_AGGREGATION_TIME);
        }
    }

    static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
