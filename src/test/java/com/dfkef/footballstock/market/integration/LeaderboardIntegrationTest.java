package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.market.dto.LeaderboardResponse;
import com.dfkef.footballstock.market.service.LeaderboardService;
import com.dfkef.footballstock.market.service.DailyAssetSnapshotService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.service.PortfolioValuationService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.context.transaction.TestTransaction;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/** D18 일일 수익률 리더보드를 실제 MySQL 관계로 검증한다. */
@DataJpaTest
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        LeaderboardService.class,
        DailyAssetSnapshotService.class,
        MarketConfigService.class,
        PortfolioValuationService.class,
        LeaderboardIntegrationTest.TestClockConfig.class
})
@Testcontainers
class LeaderboardIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-08-30T12:00:00Z");
    private static final String PREVIOUS_DATE = "2026-08-29";
    private static final long PLAYER_ID = 1L;

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private LeaderboardService leaderboardService;

    @Autowired
    private DailyAssetSnapshotService dailyAssetSnapshotService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** 독립 평가 트랜잭션에서 준비 데이터를 읽을 수 있도록 테스트의 외부 트랜잭션을 끝낸다. */
    @BeforeEach
    void prepareCommittedFixtures() {
        TestTransaction.end();
    }

    /** 기존 검증 데이터만 정리한다. 평가 트랜잭션이 커밋한 행도 함께 지운다. */
    @AfterEach
    void clearFixtures() {
        // 이 클래스 전용 컨테이너의 원장은 append-only 트리거를 유지한 채 비운다.
        jdbcTemplate.execute("TRUNCATE TABLE account_transaction");
        jdbcTemplate.update("DELETE FROM bot_config WHERE bot_id IN (40, 50)");
        jdbcTemplate.update("DELETE FROM member_daily_asset_snapshot WHERE member_id IN (10, 20, 30, 40, 50)");
        jdbcTemplate.update("DELETE FROM wallet WHERE member_id IN (10, 20, 30, 40, 50)");
        jdbcTemplate.update("DELETE FROM member WHERE id IN (10, 20, 30, 40, 50)");
        jdbcTemplate.update("DELETE FROM player WHERE id = ?", PLAYER_ID);
    }

    @Test
    @DisplayName("오늘 외부 지급액을 뺀 일일 수익률이 높은 회원부터 순위를 매긴다")
    void ranksByDailyReturnAfterExternalPaymentAdjustment() {
        insertMember(10L, "alice@example.com", "Alice", "USER");
        insertMember(20L, "bob@example.com", "Bob", "USER");
        insertWallet(10L, 1_300_000L);
        insertWallet(20L, 1_100_000L);
        insertSnapshot(10L, 1_000_000L);
        insertSnapshot(20L, 1_000_000L);
        insertDailyBonus(10L, 100_000L);

        dailyAssetSnapshotService.refreshToday();

        // 요청 시각이나 정각 추정값이 아니라 저장된 평가 시각을 반환해야 한다.
        Instant evaluatedAt = NOW.minusSeconds(15);
        jdbcTemplate.update("""
                UPDATE member_daily_asset_snapshot
                SET evaluated_at = DATE_SUB(evaluated_at, INTERVAL 15 SECOND)
                WHERE snapshot_date = ?
                """, Date.valueOf("2026-08-30"));

        List<LeaderboardResponse> leaderboard = leaderboardService.getLeaderboard();

        JsonMapper mapper = JsonMapper.builder().build();
        assertEquals(evaluatedAt.toString(), mapper.readTree(mapper.writeValueAsString(leaderboard.getFirst()))
                .path("evaluatedAt").asString());
        for (LeaderboardService.LeaderboardMetric metric : LeaderboardService.LeaderboardMetric.values()) {
            assertEquals(evaluatedAt.toString(), mapper.readTree(mapper.writeValueAsString(
                    leaderboardService.getMyRanking(10L, metric, false))).path("evaluatedAt").asString());
            assertEquals(evaluatedAt.toString(), mapper.readTree(mapper.writeValueAsString(
                    leaderboardService.getLeaderboard(metric, false).getFirst())).path("evaluatedAt").asString());
        }

        assertEquals(List.of(
                // 오늘 배당 기록이 없으므로 일일 배당액은 0
                new LeaderboardResponse(1, 10L, "Alice", "USER", 1_300_000L, 2_000L, 0L, evaluatedAt),
                new LeaderboardResponse(2, 20L, "Bob", "USER", 1_100_000L, 1_000L, 0L, evaluatedAt)
        ), leaderboard);
    }

    @Test
    @DisplayName("전날 스냅샷이 없는 회원과 시장조성 봇은 제외하고 방향성 봇은 포함한다")
    void excludesIneligibleMembersAndMarketMaker() {
        insertMember(30L, "new-user@example.com", "NewUser", "USER");
        insertMember(40L, "mm@example.com", "MarketMaker", "BOT");
        insertMember(50L, "value@example.com", "ValueBot", "BOT");
        insertWallet(30L, 9_000_000L);
        insertWallet(40L, 2_000_000L);
        insertWallet(50L, 1_050_000L);
        insertSnapshot(40L, 1_000_000L);
        insertSnapshot(50L, 1_000_000L);
        insertPlayer();
        insertBotConfig(40L, "MM");
        insertBotConfig(50L, "VALUE");

        dailyAssetSnapshotService.refreshToday();

        List<LeaderboardResponse> leaderboard = leaderboardService.getLeaderboard();

        assertEquals(List.of(
                new LeaderboardResponse(1, 50L, "ValueBot", "BOT", 1_050_000L, 500L, 0L, NOW)
        ), leaderboard);
    }

    private void insertMember(long memberId, String email, String nickname, String role) {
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

    private void insertWallet(long memberId, long balanceUnit) {
        jdbcTemplate.update(
                """
                INSERT INTO wallet (member_id, balance, locked_balance, version)
                VALUES (?, ?, 0, 0)
                """,
                memberId,
                balanceUnit
        );
    }

    private void insertSnapshot(long memberId, long totalAssetUnit) {
        jdbcTemplate.update(
                """
                INSERT INTO member_daily_asset_snapshot
                    (member_id, member_role, snapshot_date, total_asset, closed_at)
                SELECT id, role, ?, ?, ? FROM member WHERE id = ?
                """,
                Date.valueOf(PREVIOUS_DATE),
                totalAssetUnit,
                Timestamp.from(NOW.minusSeconds(12L * 3_600L)),
                memberId
        );
    }

    private void insertDailyBonus(long memberId, long amountUnit) {
        insertAccountEntry("daily-bonus", "USER", memberId, amountUnit);
        insertAccountEntry("daily-bonus", "BONUS_POOL", null, -amountUnit);
    }

    private void insertAccountEntry(
            String groupId,
            String accountType,
            Long memberId,
            long cashDeltaUnit
    ) {
        jdbcTemplate.update(
                """
                INSERT INTO account_transaction
                    (group_id, account_type, member_id, player_id,
                     cash_delta, share_delta, reason, ref_id, created_at)
                VALUES (?, ?, ?, NULL, ?, 0, 'DAILY_BONUS', NULL, ?)
                """,
                groupId,
                accountType,
                memberId,
                cashDeltaUnit,
                Timestamp.from(NOW.minusSeconds(3_600L))
        );
    }

    private void insertPlayer() {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, external_player_id, name, photo_url, team, position,
                     market_value_eur_k, listing_price, total_shares,
                     es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, 10001, 'Erling Haaland', NULL, 'Manchester City', 'FW',
                        100000, 1000, 10000, 10000, 4000, 'HIGH', 'LISTED', ?)
                """,
                PLAYER_ID,
                Timestamp.from(NOW.minusSeconds(20L * 86_400L))
        );
    }

    private void insertBotConfig(long botId, String strategy) {
        jdbcTemplate.update(
                """
                INSERT INTO bot_config
                    (bot_id, player_id, strategy, status, status_changed_at, params)
                VALUES (?, ?, ?, 'ACTIVE', ?, '{}')
                """,
                botId,
                PLAYER_ID,
                strategy,
                Timestamp.from(NOW.minusSeconds(86_400L))
        );
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        /** 평가 시점을 테스트 본문에서만 제어한다. 기존 자산 추이 테스트와 같은 구성이다. */
        @Bean
        static BeanFactoryPostProcessor disableScheduledTicks() {
            return beanFactory -> {
                String name = org.springframework.scheduling.config.TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
                if (beanFactory instanceof BeanDefinitionRegistry registry && registry.containsBeanDefinition(name)) {
                    registry.removeBeanDefinition(name);
                }
            };
        }

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
