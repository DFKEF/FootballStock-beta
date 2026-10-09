package com.dfkef.footballstock.player.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/** SQL 문자·reflection 검사와 별도로 실제 MySQL의 저장·조회·참조 계약을 검증한다. */
@ActiveProfiles("test")
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(CompetitionCatalogSync.class)
@Testcontainers
class LeagueStrengthPersistenceTest {
    @Container
    @ServiceConnection
    static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withCommand("--log-bin-trust-function-creators=1");
    @Autowired JdbcTemplate jdbc;
    @Autowired LeagueStrengthSnapshotRepository snapshots;
    @Autowired CompetitionCatalogSync catalogSync;

    @Test
    void latestVintageIsChosenWithinSourceWithoutFallingBackForMissingLeague() {
        insertCompetition(39L);
        insertCompetition(78L);
        insertSnapshot("OPTA", "2026-09-01", 39L);
        insertSnapshot("OPTA", "2026-09-02", 78L);
        insertSnapshot("OTHER", "2026-10-01", 39L);
        LocalDate latest = snapshots.findLatestSourceAsOfDate("OPTA").orElseThrow();
        assertEquals(LocalDate.of(2026, 9, 2), latest);
        assertTrue(snapshots.findBySourceAndSourceAsOfDateAndLeagueId("OPTA", latest, 39L).isEmpty());
        assertEquals(78L, snapshots.findBySourceAndSourceAsOfDateAndLeagueId("OPTA", latest, 78L)
                .orElseThrow().getLeagueId());
        assertEquals(1L, snapshots.countBySourceAndSourceAsOfDate("OPTA", latest));
        assertTrue(snapshots.findLatestSourceAsOfDate("UNKNOWN").isEmpty());
    }

    @Test
    void sourceLeagueAndDateAreUniqueWhileOtherSourcesAndDatesAreAllowed() {
        insertCompetition(39L);
        insertCompetition(78L);
        insertSnapshot("OPTA", "2026-09-01", 39L);
        insertSnapshot("OPTA", "2026-09-01", 78L);
        insertSnapshot("OPTA", "2026-09-02", 39L);
        insertSnapshot("OTHER", "2026-09-01", 39L);
        assertThrows(DataIntegrityViolationException.class, () -> insertSnapshot("OPTA", "2026-09-01", 39L));
        assertEquals(4L, snapshots.count());
        LocalDate sharedDate = LocalDate.of(2026, 9, 1);
        assertEquals(2L, snapshots.countBySourceAndSourceAsOfDate("OPTA", sharedDate));
        assertEquals(78L, snapshots.findBySourceAndSourceAsOfDateAndLeagueId("OPTA", sharedDate, 78L)
                .orElseThrow().getLeagueId());
    }

    @Test
    void strengthCannotReferenceAMissingCompetition() {
        assertThrows(DataIntegrityViolationException.class, () -> insertSnapshot("OPTA", "2026-09-01", 999L));
        assertEquals(0L, snapshots.count());
    }

    @Test
    void catalogSyncRetainsCompetitionReferencedByAnyStrengthVintage() {
        insertCompetition(39L);
        jdbc.update("INSERT INTO competition_classification (api_football_league_id, competition_type) VALUES (39, 'DOMESTIC_LEAGUE')");
        insertSnapshot("OTHER", "2026-09-01", 39L);
        var result = catalogSync.sync(Set.of(CompetitionType.DOMESTIC_LEAGUE), List.of());
        assertEquals(0, result.deleted());
        assertEquals(List.of(39L), result.keptLeagueIds());
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM competition WHERE api_football_league_id = 39", Long.class));
        jdbc.update("DELETE FROM competition_classification WHERE api_football_league_id = 39");
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbc.update("DELETE FROM competition WHERE api_football_league_id = 39"));
    }

    private void insertCompetition(long id) {
        jdbc.update("INSERT INTO competition (api_football_league_id, country_name, name, listing_supported, fixture_supported) VALUES (?, 'England', 'League', TRUE, TRUE)", id);
    }
    private void insertSnapshot(String source, String date, long leagueId) {
        jdbc.update("INSERT INTO league_strength_snapshot (source, league_id, source_as_of_date, league_rank, raw_source_score_milli, strength_multiplier_milli, fetched_at) VALUES (?, ?, ?, 1, 90000, 1000, '2026-09-01 00:00:00')", source, leagueId, date);
    }
}
