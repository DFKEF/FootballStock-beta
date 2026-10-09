package com.dfkef.footballstock.feed.repository;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.data.domain.PageRequest;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
@org.springframework.test.context.ActiveProfiles("test")
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class FixtureRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");

    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(
            DockerImageName.parse("mysql:8.4")
    ).withCommand("--log-bin-trust-function-creators=1");

    @Autowired
    private FixtureRepository fixtureRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("시작 임박·지난 SCHEDULED 경기와 LIVE 경기를 API 폴링 후보에 포함한다")
    void includesOddslessAndOverdueFixturesInPollingCandidates() {
        // given — 폴링 대상과 시간·provider 조건에서 벗어난 경기를 함께 저장한다.
        saveFixture("overdue", "API_FOOTBALL", FixtureStatus.SCHEDULED, NOW.minusSeconds(60));
        saveFixture("imminent", "API_FOOTBALL", FixtureStatus.SCHEDULED, NOW.plusSeconds(299));
        saveFixture("live", "API_FOOTBALL", FixtureStatus.LIVE, NOW.plusSeconds(600));
        saveFixture("not-due", "API_FOOTBALL", FixtureStatus.SCHEDULED, NOW.plusSeconds(301));
        saveFixture("manual", "MANUAL", FixtureStatus.SCHEDULED, NOW.minusSeconds(120));

        // when — 다음 폴링 시각까지 시작할 API 경기와 현재 LIVE 경기를 조회한다.
        List<Fixture> fixtureList = fixtureRepository.findPollingCandidates(
                "API_FOOTBALL",
                FixtureStatus.SCHEDULED,
                FixtureStatus.LIVE,
                NOW.plusSeconds(300)
        );

        // then — 시작 임박·overdue·LIVE 경기만 킥오프 순서대로 반환한다.
        assertEquals(
                List.of("overdue", "imminent", "live"),
                fixtureList.stream().map(Fixture::getExternalFixtureId).toList()
        );
    }

    @Test
    @DisplayName("종료 시각보다 늦은 기준 시각으로만 FINISHED 경기를 DB에서 다시 찾는다")
    void restoresSettlementTargetAfterFinishedAtBoundary() {
        // Given: FT 시각과 상태가 DB에 저장되어 프로세스 메모리 없이도 복구 가능한 경기다.
        Instant finishedAt = NOW;
        Fixture fixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId("settlement-boundary")
                .competition("Premier League")
                .homeTeam("Home")
                .awayTeam("Away")
                .kickoffAt(NOW.minusSeconds(7_200))
                .status(FixtureStatus.LIVE)
                .build();
        fixture.finish(finishedAt);
        fixtureRepository.saveAndFlush(fixture);

        // When: 종료 시각과 그보다 1초 늦은 기준 시각으로 DB를 다시 조회한다.
        List<Fixture> atFinishedAt = fixtureRepository.findByStatusAndFinishedAtBefore(
                FixtureStatus.FINISHED, finishedAt);
        List<Fixture> afterFinishedAt = fixtureRepository.findByStatusAndFinishedAtBefore(
                FixtureStatus.FINISHED, finishedAt.plusSeconds(1));

        // Then: 메서드 이름대로 같은 시각은 제외하고 더 늦은 기준에서 복구한다.
        assertEquals(List.of(), atFinishedAt);
        assertEquals(List.of("settlement-boundary"),
                afterFinishedAt.stream().map(Fixture::getExternalFixtureId).toList());
    }

    @Test
    @DisplayName("선수 명단의 현재 이후 SCHEDULED 경기 중 가장 가까운 상대를 조회한다")
    void findsNextFixtureForPlayer() {
        jdbcTemplate.update(
                """
                INSERT INTO player
                    (id, name, team, position, market_value_eur_k, listing_price,
                     total_shares, es0_baseline_milli, dividend_unit,
                     bot_intensity, status, listed_at)
                VALUES (1, 'Player', 'Home', 'FW', 100000, 1000,
                        10000, 1000, 10, 'HIGH', 'LISTED', ?)
                """,
                NOW.minusSeconds(86_400));
        Fixture later = saveFixture(
                "later", "API_FOOTBALL", FixtureStatus.SCHEDULED, NOW.plusSeconds(7_200));
        Fixture next = saveFixture(
                "next", "API_FOOTBALL", FixtureStatus.SCHEDULED, NOW.plusSeconds(3_600));
        Fixture live = saveFixture(
                "live-player", "API_FOOTBALL", FixtureStatus.LIVE, NOW.plusSeconds(1_800));
        for (Fixture fixture : List.of(later, next, live)) {
            jdbcTemplate.update(
                    """
                    INSERT INTO fixture_listed_player
                        (fixture_id, player_id, team_side, external_team_id)
                    VALUES (?, 1, 'HOME', 50)
                    """,
                    fixture.getId());
        }

        FixtureRepository.NextFixtureRow result = fixtureRepository
                .findNextFixtures(
                        1L,
                        FixtureStatus.SCHEDULED,
                        NOW,
                        PageRequest.of(0, 1))
                .getFirst();

        assertEquals("HOME", result.getSide().name());
        assertEquals("Away", result.getFixture().getAwayTeam());
        assertEquals(NOW.plusSeconds(3_600), result.getFixture().getKickoffAt());
    }

    private Fixture saveFixture(
            String externalFixtureId,
            String provider,
            FixtureStatus status,
            Instant kickoffAt
    ) {
        return fixtureRepository.save(Fixture.builder()
                .provider(provider)
                .externalFixtureId(externalFixtureId)
                .competition("Premier League")
                .homeTeam("Home")
                .awayTeam("Away")
                .kickoffAt(kickoffAt)
                .status(status)
                .build());
    }
}
