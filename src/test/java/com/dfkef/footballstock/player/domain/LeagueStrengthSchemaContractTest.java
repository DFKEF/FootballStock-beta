package com.dfkef.footballstock.player.domain;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import jakarta.persistence.Table;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class LeagueStrengthSchemaContractTest {

    @Test
    void v1DefinesCompetitionCatalogClassificationAndLeagueStrengthSnapshot() throws IOException {
        String migration;
        try (var input = getClass().getResourceAsStream(
                "/db/migration/V1__create_member.sql")) {
            assertNotNull(input);
            migration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertTrue(migration.contains("CREATE TABLE competition"));
        assertTrue(migration.contains("api_football_league_id BIGINT"));
        assertTrue(migration.contains("listing_supported      BOOLEAN      NOT NULL"));
        assertTrue(migration.contains("fixture_supported      BOOLEAN      NOT NULL"));
        assertTrue(migration.contains("CREATE TABLE competition_classification"));
        assertTrue(migration.contains(
                "FOREIGN KEY (api_football_league_id) REFERENCES competition (api_football_league_id)"));

        assertTrue(migration.contains("CREATE TABLE league_strength_snapshot"));
        assertTrue(migration.contains("league_id"));
        assertTrue(migration.contains("league_rank"));
        assertTrue(migration.contains("raw_source_score_milli"));
        assertTrue(migration.contains("strength_multiplier_milli"));
        assertTrue(migration.contains("source_as_of_date"));
        assertTrue(migration.contains(
                "UNIQUE KEY uk_league_strength_snapshot (source, league_id, source_as_of_date)"));
        assertTrue(migration.contains(
                "FOREIGN KEY (league_id) REFERENCES competition (api_football_league_id)"));

        assertFalse(migration.contains("league_ranking_support_snapshot"));
        assertFalse(migration.contains("opta_overall_rating_milli"));
        assertFalse(migration.contains("fixtures_players_statistics"));
    }

    @Test
    void snapshotEntityIdentifiesVintageBySourceAndSourceAsOfDate() throws Exception {
        assertField("leagueId", long.class);
        assertField("leagueRank", int.class);
        assertField("rawSourceScoreMilli", long.class);
        assertField("strengthMultiplierMilli", long.class);
        assertField("source", String.class);
        assertField("sourceAsOfDate", LocalDate.class);
        assertField("fetchedAt", Instant.class);

        assertNoField("countryName");
        assertNoField("leagueName");
        assertNoField("playersStatistics");
        assertNoField("fixturesPlayersStatistics");

        Table table = LeagueStrengthSnapshot.class.getAnnotation(Table.class);
        assertNotNull(table);
        assertArrayEquals(
                new String[]{"source", "league_id", "source_as_of_date"},
                table.uniqueConstraints()[0].columnNames());
    }

    @Test
    void repositoryLooksUpLatestVintageThenLeagueAndChecksReferences() throws Exception {
        Method latestVintage = LeagueStrengthSnapshotRepository.class.getMethod(
                "findLatestSourceAsOfDate",
                String.class);
        assertTrue(Optional.class.isAssignableFrom(latestVintage.getReturnType()));

        Method withinVintage = LeagueStrengthSnapshotRepository.class.getMethod(
                "findBySourceAndSourceAsOfDateAndLeagueId",
                String.class,
                LocalDate.class,
                long.class);
        assertTrue(Optional.class.isAssignableFrom(withinVintage.getReturnType()));
        assertTrue(boolean.class.equals(LeagueStrengthSnapshotRepository.class
                .getMethod("existsByLeagueId", long.class)
                .getReturnType()));
    }

    private static void assertField(String name, Class<?> type) throws Exception {
        Field field = LeagueStrengthSnapshot.class.getDeclaredField(name);
        assertTrue(type.equals(field.getType()));
    }

    private static void assertNoField(String name) {
        assertFalse(Arrays.stream(LeagueStrengthSnapshot.class.getDeclaredFields())
                .anyMatch(field -> field.getName().equals(name)));
    }
}
