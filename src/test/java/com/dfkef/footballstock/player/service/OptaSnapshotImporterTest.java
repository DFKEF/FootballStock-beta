package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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

    @Test
    @DisplayName("같은 기준일의 같은 불변 스냅샷을 다시 가져오면 중복 저장하지 않는다")
    void sameImmutableSnapshotIsIdempotent() throws Exception {
        Path optaCsv = tempDir.resolve("opta-idempotent.csv");
        Files.writeString(optaCsv, """
                as_of_date,rank,opta_league_id,country_name,overall_rating
                2026-07-24,1,mapped,England,79.0
                """);
        Path crosswalkCsv = tempDir.resolve("crosswalk-idempotent.csv");
        Files.writeString(crosswalkCsv, """
                as_of_date,opta_rank,opta_league_id,opta_overall_rating,match_status,api_football_league_id
                2026-07-24,1,mapped,79.0,matched_exact,39
                """);

        CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
        LeagueStrengthSnapshotRepository snapshotRepository =
                mock(LeagueStrengthSnapshotRepository.class);
        OptaSnapshotImporter importer = importer(competitionRepository, snapshotRepository);
        when(competitionRepository.findAllById(Set.of(39L)))
                .thenReturn(List.of(competition(39L)));
        when(snapshotRepository.findAllBySourceAndSourceAsOfDate(
                "OPTA", LocalDate.parse("2026-07-24")))
                .thenReturn(List.of(snapshot(1, 79_000L, 1_000L)));

        int importedCount = importer.importSnapshot(optaCsv, crosswalkCsv);

        assertEquals(0, importedCount);
        verify(snapshotRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("같은 기준일·리그의 기존 불변 스냅샷 값이 다르면 덮어쓰지 않고 실패한다")
    void conflictingImmutableSnapshotIsRejected() throws Exception {
        Path optaCsv = tempDir.resolve("opta-conflict.csv");
        Files.writeString(optaCsv, """
                as_of_date,rank,opta_league_id,country_name,overall_rating
                2026-07-24,1,mapped,England,79.0
                """);
        Path crosswalkCsv = tempDir.resolve("crosswalk-conflict.csv");
        Files.writeString(crosswalkCsv, """
                as_of_date,opta_rank,opta_league_id,opta_overall_rating,match_status,api_football_league_id
                2026-07-24,1,mapped,79.0,matched_exact,39
                """);

        CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
        LeagueStrengthSnapshotRepository snapshotRepository =
                mock(LeagueStrengthSnapshotRepository.class);
        OptaSnapshotImporter importer = importer(competitionRepository, snapshotRepository);
        when(competitionRepository.findAllById(Set.of(39L)))
                .thenReturn(List.of(competition(39L)));
        when(snapshotRepository.findAllBySourceAndSourceAsOfDate(
                "OPTA", LocalDate.parse("2026-07-24")))
                .thenReturn(List.of(snapshot(1, 78_000L, 1_000L)));

        assertThrows(IllegalStateException.class,
                () -> importer.importSnapshot(optaCsv, crosswalkCsv));
        verify(snapshotRepository, never()).saveAll(any());
    }

    @Test
    @DisplayName("승인된 API-Football 대회가 카탈로그에 없으면 스냅샷을 만들지 않는다")
    void missingCompetitionCatalogEntryIsRejected() throws Exception {
        Path optaCsv = tempDir.resolve("opta-missing-competition.csv");
        Files.writeString(optaCsv, """
                as_of_date,rank,opta_league_id,country_name,overall_rating
                2026-07-24,1,mapped,England,79.0
                """);
        Path crosswalkCsv = tempDir.resolve("crosswalk-missing-competition.csv");
        Files.writeString(crosswalkCsv, """
                as_of_date,opta_rank,opta_league_id,opta_overall_rating,match_status,api_football_league_id
                2026-07-24,1,mapped,79.0,matched_exact,39
                """);

        CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
        LeagueStrengthSnapshotRepository snapshotRepository =
                mock(LeagueStrengthSnapshotRepository.class);
        OptaSnapshotImporter importer = importer(competitionRepository, snapshotRepository);
        when(competitionRepository.findAllById(Set.of(39L))).thenReturn(List.of());

        assertThrows(IllegalStateException.class,
                () -> importer.importSnapshot(optaCsv, crosswalkCsv));
        verifyNoInteractions(snapshotRepository);
    }

    private OptaSnapshotImporter importer(
            CompetitionRepository competitionRepository,
            LeagueStrengthSnapshotRepository snapshotRepository
    ) {
        return new OptaSnapshotImporter(
                competitionRepository,
                new LeagueStrengthCalculator(),
                snapshotRepository,
                Clock.fixed(Instant.parse("2026-07-25T00:00:00Z"), ZoneOffset.UTC)
        );
    }

    private Competition competition(long leagueId) {
        return Competition.builder()
                .apiFootballLeagueId(leagueId)
                .countryName("England")
                .name("Premier League")
                .build();
    }

    private LeagueStrengthSnapshot snapshot(
            int rank,
            long rawScoreMilli,
            long multiplierMilli
    ) {
        return LeagueStrengthSnapshot.builder()
                .source("OPTA")
                .leagueId(39L)
                .sourceAsOfDate(LocalDate.parse("2026-07-24"))
                .leagueRank(rank)
                .rawSourceScoreMilli(rawScoreMilli)
                .strengthMultiplierMilli(multiplierMilli)
                .fetchedAt(Instant.parse("2026-07-24T12:00:00Z"))
                .build();
    }
}
