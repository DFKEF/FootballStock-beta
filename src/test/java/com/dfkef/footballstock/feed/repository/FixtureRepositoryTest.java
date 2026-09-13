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
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

@DataJpaTest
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

    @Test
    @DisplayName("배당이 없는 지난 SCHEDULED 경기와 LIVE 경기도 API 폴링 후보에 포함한다")
    void includesOddslessAndOverdueFixturesInPollingCandidates() {
        // given — 폴링 대상과 시간·provider 조건에서 벗어난 경기를 함께 저장한다.
        saveFixture("overdue", "API_FOOTBALL", FixtureStatus.SCHEDULED, NOW.minusSeconds(60));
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

        // then — odds가 없는 overdue·LIVE 경기만 킥오프 순서대로 반환한다.
        assertEquals(
                List.of("overdue", "live"),
                fixtureList.stream().map(Fixture::getExternalFixtureId).toList()
        );
    }

    private void saveFixture(
            String externalFixtureId,
            String provider,
            FixtureStatus status,
            Instant kickoffAt
    ) {
        fixtureRepository.save(Fixture.builder()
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
