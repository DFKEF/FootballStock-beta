package com.dfkef.footballstock.user.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.dfkef.footballstock.market.service.PortfolioValuationService;
import com.dfkef.footballstock.user.service.WalletService;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/** 일별 총자산 적재와 기간별 자산 추이를 실제 MySQL 스키마로 검증한다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        WalletService.class,
        PortfolioValuationService.class,
        WalletAssetHistoryIntegrationTest.TestClockConfig.class
})
@Testcontainers
class WalletAssetHistoryIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-08-28T00:00:00Z");
    private static final long MEMBER_ID = 10L;
    private static final long BOT_ID = 20L;
    private static final long PLAYER_ID = 1L;

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private WalletService walletService;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        insertMember(MEMBER_ID, "gunho@example.com", "Gunho", "USER");
        insertMember(BOT_ID, "bot@example.com", "Bot", "BOT");
        insertWallet(MEMBER_ID, 1_000_000L, 500_000L);
        insertWallet(BOT_ID, 2_000_000L, 0L);
        insertPlayer();
        insertHolding(MEMBER_ID, 2L, 1L, 2_500_000L);
    }

    @Test
    @DisplayName("UTC 자정 마감은 모든 회원의 예약 포함 총자산을 직전 UTC 날짜로 적재한다")
    void snapshotsPreviousUtcDateAsTotalAsset() {
        invokeDailySnapshot();

        Map<Long, Long> totalAssetByMemberId = jdbcTemplate.query(
                """
                SELECT member_id, total_asset
                FROM member_daily_asset_snapshot
                WHERE snapshot_date = ?
                ORDER BY member_id
                """,
                resultSet -> {
                    java.util.LinkedHashMap<Long, Long> result = new java.util.LinkedHashMap<>();
                    while (resultSet.next()) {
                        result.put(resultSet.getLong("member_id"), resultSet.getLong("total_asset"));
                    }
                    return result;
                },
                Date.valueOf("2026-08-27")
        );

        assertEquals(Map.of(
                MEMBER_ID, 4_500_000L,
                BOT_ID, 2_000_000L
        ), totalAssetByMemberId);
    }

    @ParameterizedTest(name = "{0} 자산 추이")
    @MethodSource("assetHistoryRanges")
    @DisplayName("자산 추이는 UTC 날짜 범위의 총자산 스냅샷만 오래된 날짜부터 반환한다")
    void returnsTotalAssetHistoryForRequestedRange(
            String rangeName,
            List<LocalDate> expectedDates,
            List<Long> expectedTotalAssetUnitList
    ) {
        insertSnapshot(MEMBER_ID, "2026-07-27", 1_000_000L);
        insertSnapshot(MEMBER_ID, "2026-07-28", 2_000_000L);
        insertSnapshot(MEMBER_ID, "2026-08-20", 3_000_000L);
        insertSnapshot(MEMBER_ID, "2026-08-21", 4_000_000L);
        insertSnapshot(MEMBER_ID, "2026-08-27", 5_000_000L);
        insertSnapshot(BOT_ID, "2026-08-27", 99_000_000L);

        List<?> points = getAssetHistory(rangeName);

        assertEquals(expectedDates, points.stream()
                .map(point -> (LocalDate) readProperty(point, "snapshotDate"))
                .toList());
        assertEquals(
                expectedTotalAssetUnitList,
                points.stream()
                        .map(point -> ((Number) readProperty(point, "totalAssetUnit")).longValue())
                        .toList()
        );
    }

    private static Stream<Arguments> assetHistoryRanges() {
        return Stream.of(
                Arguments.of("WEEK_1", List.of(
                        LocalDate.parse("2026-08-21"),
                        LocalDate.parse("2026-08-27")
                ), List.of(4_000_000L, 5_000_000L)),
                Arguments.of("MONTH_1", List.of(
                        LocalDate.parse("2026-07-28"),
                        LocalDate.parse("2026-08-20"),
                        LocalDate.parse("2026-08-21"),
                        LocalDate.parse("2026-08-27")
                ), List.of(2_000_000L, 3_000_000L, 4_000_000L, 5_000_000L)),
                Arguments.of("ALL", List.of(
                        LocalDate.parse("2026-07-27"),
                        LocalDate.parse("2026-07-28"),
                        LocalDate.parse("2026-08-20"),
                        LocalDate.parse("2026-08-21"),
                        LocalDate.parse("2026-08-27")
                ), List.of(1_000_000L, 2_000_000L, 3_000_000L, 4_000_000L, 5_000_000L))
        );
    }

    private void invokeDailySnapshot() {
        try {
            Class<?> serviceClass = Class.forName(
                    "com.dfkef.footballstock.market.service.DailyAssetSnapshotService");
            Constructor<?> constructor = serviceClass.getDeclaredConstructors()[0];
            constructor.setAccessible(true);
            Object[] dependencies = Arrays.stream(constructor.getParameterTypes())
                    .map(applicationContext::getBean)
                    .toArray();
            Object service = constructor.newInstance(dependencies);
            serviceClass.getMethod("snapshotPreviousDay").invoke(service);
        } catch (ReflectiveOperationException exception) {
            throw contractFailure("DailyAssetSnapshotService.snapshotPreviousDay 계약이 필요합니다", exception);
        }
    }

    private List<?> getAssetHistory(String rangeName) {
        Method method = Arrays.stream(WalletService.class.getMethods())
                .filter(candidate -> candidate.getName().equals("getAssetHistory"))
                .filter(candidate -> candidate.getParameterCount() == 2)
                .findFirst()
                .orElseThrow(() -> new AssertionError(
                        "WalletService.getAssetHistory(memberId, range) 계약이 필요합니다"));

        try {
            Class<? extends Enum> rangeType = method.getParameterTypes()[1].asSubclass(Enum.class);
            Enum<?> range = Enum.valueOf(rangeType, rangeName);
            return (List<?>) method.invoke(walletService, MEMBER_ID, range);
        } catch (ReflectiveOperationException | IllegalArgumentException exception) {
            throw contractFailure("WalletService 자산 추이 계약을 호출할 수 없습니다", exception);
        }
    }

    private Object readProperty(Object target, String property) {
        assertNotNull(target, property + " 응답이 필요합니다");
        try {
            return target.getClass().getMethod(property).invoke(target);
        } catch (NoSuchMethodException ignored) {
            try {
                String getter = "get" + Character.toUpperCase(property.charAt(0))
                        + property.substring(1);
                return target.getClass().getMethod(getter).invoke(target);
            } catch (ReflectiveOperationException exception) {
                throw contractFailure(property + " 응답 필드가 필요합니다", exception);
            }
        } catch (ReflectiveOperationException exception) {
            throw contractFailure(property + " 응답 필드를 읽을 수 없습니다", exception);
        }
    }

    private AssertionError contractFailure(String message, Exception exception) {
        Throwable cause = exception instanceof InvocationTargetException
                ? ((InvocationTargetException) exception).getTargetException()
                : exception;
        return new AssertionError(message, cause);
    }

    private void insertMember(
            long memberId,
            String email,
            String nickname,
            String role
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO member
                    (id, email, password_hash, nickname, role, created_at)
                VALUES (?, ?, 'encoded-password', ?, ?, ?)
                """,
                memberId,
                email,
                nickname,
                role,
                Timestamp.from(NOW.minusSeconds(30L * 86_400L))
        );
    }

    private void insertWallet(long memberId, long balanceUnit, long lockedBalanceUnit) {
        jdbcTemplate.update(
                """
                INSERT INTO wallet (member_id, balance, locked_balance, version)
                VALUES (?, ?, ?, 0)
                """,
                memberId,
                balanceUnit,
                lockedBalanceUnit
        );
    }

    private void insertPlayer() {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, external_player_id, name, photo_url, team, position,
                     market_value_eur_m, listing_price, total_shares,
                     es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, 10001, 'Erling Haaland', NULL, 'Manchester City', 'FW',
                        100, 1000, 10000, 10000, 4000, 'MEDIUM', 'LISTED', ?)
                """,
                PLAYER_ID,
                Timestamp.from(NOW.minusSeconds(20L * 86_400L))
        );
    }

    private void insertHolding(
            long memberId,
            long quantity,
            long lockedQuantity,
            long totalCostUnit
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO holding
                    (member_id, player_id, quantity, locked_quantity, total_cost, version)
                VALUES (?, ?, ?, ?, ?, 0)
                """,
                memberId,
                PLAYER_ID,
                quantity,
                lockedQuantity,
                totalCostUnit
        );
    }

    private void insertSnapshot(
            long memberId,
            String snapshotDate,
            long totalAssetUnit
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO member_daily_asset_snapshot
                    (member_id, snapshot_date, total_asset)
                VALUES (?, ?, ?)
                """,
                memberId,
                Date.valueOf(snapshotDate),
                totalAssetUnit
        );
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
