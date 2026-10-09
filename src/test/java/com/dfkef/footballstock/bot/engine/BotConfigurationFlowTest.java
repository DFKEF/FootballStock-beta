package com.dfkef.footballstock.bot.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import java.util.List;
import org.junit.jupiter.api.Test;

class BotConfigurationFlowTest {

    @org.junit.jupiter.api.Nested
    @org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
    @org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase(
            replace = org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase.Replace.NONE)
    @org.springframework.test.context.ActiveProfiles("test")
    @org.testcontainers.junit.jupiter.Testcontainers
    class ActiveConfigQuery {
        @org.testcontainers.junit.jupiter.Container
        @org.springframework.boot.testcontainers.service.connection.ServiceConnection
        static final org.testcontainers.mysql.MySQLContainer MYSQL = new org.testcontainers.mysql.MySQLContainer(
                org.testcontainers.utility.DockerImageName.parse("mysql:8.4"))
                .withCommand("--log-bin-trust-function-creators=1");

        @org.springframework.beans.factory.annotation.Autowired
        BotConfigRepository repository;

        @org.springframework.beans.factory.annotation.Autowired
        org.springframework.jdbc.core.JdbcTemplate jdbc;

        @org.springframework.beans.factory.annotation.Autowired
        jakarta.persistence.EntityManager entityManager;

        @Test
        void fetchesActiveBotsInIdOrderWithPlayerAndMemberLoadedByOneQuery() {
            // 봇 순서와 은퇴 필터가 드러나는 실제 행을 준비한다.
            jdbc.update("""
                    INSERT INTO player (id,name,team,position,market_value_eur_k,listing_price,total_shares,
                        es0_baseline_milli,dividend_unit,bot_intensity,status,listed_at)
                    VALUES (901,'query player','team','FW',100000,6000,10000,1000,100,'HIGH','LISTED','2026-08-01')
                    """);
            for (long id : List.of(903L, 901L, 902L)) {
                jdbc.update("""
                        INSERT INTO member (id,email,password_hash,nickname,role,created_at)
                        VALUES (?,?,'hash',?,'BOT','2026-08-01')
                        """, id, "query-" + id + "@test.local", "query-" + id);
                jdbc.update("""
                        INSERT INTO bot_config (bot_id,player_id,strategy,status,status_changed_at,params)
                        VALUES (?,901,'PANIC',?,'2026-08-01','{}')
                        """, id, id == 902L ? "RETIRED" : "ACTIVE");
            }
            entityManager.clear();
            var statistics = entityManager.getEntityManagerFactory()
                    .unwrap(org.hibernate.engine.spi.SessionFactoryImplementor.class).getStatistics();
            statistics.clear();

            // 관리 컨텍스트를 비운 뒤에도 연관 객체를 추가 조회 없이 읽을 수 있어야 한다.
            List<BotConfig> bots = repository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE);
            entityManager.clear();
            assertEquals(List.of(901L, 903L), bots.stream().map(BotConfig::getBotId).toList());
            bots.forEach(bot -> {
                assertTrue(org.hibernate.Hibernate.isInitialized(bot.getMember()));
                assertTrue(org.hibernate.Hibernate.isInitialized(bot.getPlayer()));
                assertEquals("query player", bot.getPlayer().getName());
                assertEquals("query-" + bot.getBotId(), bot.getMember().getNickname());
            });
            assertEquals(1L, statistics.getPrepareStatementCount());
        }
    }

}
