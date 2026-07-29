package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class OptaSnapshotImporterTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("전체 Opta 최고점을 기준으로 승인된 crosswalk 행만 스냅샷으로 저장한다")
    @SuppressWarnings("unchecked")
    void importsApprovedMappingsAgainstFullOptaBaseline() throws Exception {
        Path optaCsv = tempDir.resolve("opta.csv");
        Files.writeString(optaCsv, """
                as_of_date,rank,opta_league_id,country_name,overall_rating
                "2026-07-24","1","top","Hong Kong, China","92.0"
                "2026-07-24","2","mapped","England","79.0"
                """);
        Path crosswalkCsv = tempDir.resolve("crosswalk.csv");
        Files.writeString(crosswalkCsv, """
                as_of_date,opta_rank,opta_league_id,opta_overall_rating,match_status,api_football_league_id
                2026-07-24,1,top,92.0,review,
                2026-07-24,2,mapped,79.0,matched_exact,39
                """);

        CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
        LeagueStrengthSnapshotRepository snapshotRepository =
                mock(LeagueStrengthSnapshotRepository.class);
        Instant fetchedAt = Instant.parse("2026-07-25T00:00:00Z");
        OptaSnapshotImporter importer = new OptaSnapshotImporter(
                competitionRepository,
                new LeagueStrengthCalculator(),
                snapshotRepository,
                Clock.fixed(fetchedAt, ZoneOffset.UTC)
        );

        when(competitionRepository.findAllById(Set.of(39L)))
                .thenReturn(List.of(Competition.builder()
                        .apiFootballLeagueId(39L)
                        .countryName("England")
                        .name("Premier League")
                        .build()));
        when(snapshotRepository.findAllBySourceAndSourceAsOfDate(
                "OPTA", LocalDate.parse("2026-07-24")))
                .thenReturn(List.of());

        int importedCount = importer.importSnapshot(optaCsv, crosswalkCsv);

        ArgumentCaptor<List<LeagueStrengthSnapshot>> captor = ArgumentCaptor.forClass(List.class);
        verify(snapshotRepository).saveAll(captor.capture());
        LeagueStrengthSnapshot saved = captor.getValue().getFirst();

        assertAll(
                () -> assertEquals(1, importedCount),
                () -> assertEquals("OPTA", saved.getSource()),
                () -> assertEquals(39L, saved.getLeagueId()),
                () -> assertEquals(LocalDate.parse("2026-07-24"), saved.getSourceAsOfDate()),
                () -> assertEquals(2, saved.getLeagueRank()),
                () -> assertEquals(79_000L, saved.getRawSourceScoreMilli()),
                () -> assertEquals(500L, saved.getStrengthMultiplierMilli()),
                () -> assertEquals(fetchedAt, saved.getFetchedAt())
        );
    }
}
