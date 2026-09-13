package com.dfkef.footballstock.market.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.market.dto.LeaderboardResponse;
import com.dfkef.footballstock.market.service.LeaderboardService;
import com.dfkef.footballstock.market.service.PortfolioValuationService;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/** D18 일일 수익률 리더보드를 실제 MySQL 관계로 검증한다. */
@Disabled("6단계: LeaderboardService와 MemberDailyAssetSnapshotRepository 연결 후 활성화")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
        LeaderboardService.class,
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
    private JdbcTemplate jdbcTemplate;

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

        List<LeaderboardResponse> leaderboard = leaderboardService.getLeaderboard();

        assertEquals(List.of(
                // 오늘 배당 기록이 없으므로 일일 배당액은 0
                new LeaderboardResponse(1, 10L, "Alice", "USER", 1_300_000L, 2_000L, 0L),
                new LeaderboardResponse(2, 20L, "Bob", "USER", 1_100_000L, 1_000L, 0L)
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

        List<LeaderboardResponse> leaderboard = leaderboardService.getLeaderboard();

        assertEquals(List.of(
                new LeaderboardResponse(1, 50L, "ValueBot", "BOT", 1_050_000L, 500L, 0L)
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
                    (member_id, snapshot_date, total_asset)
                VALUES (?, ?, ?)
                """,
                memberId,
                Date.valueOf(PREVIOUS_DATE),
                totalAssetUnit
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
                     market_value_eur_m, listing_price, total_shares,
                     es0_baseline_milli, dividend_unit, bot_intensity, status, listed_at)
                VALUES (?, 10001, 'Erling Haaland', NULL, 'Manchester City', 'FW',
                        100, 1000, 10000, 10000, 4000, 'HIGH', 'LISTED', ?)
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

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
