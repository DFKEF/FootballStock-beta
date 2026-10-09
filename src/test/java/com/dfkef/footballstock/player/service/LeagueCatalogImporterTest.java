package com.dfkef.footballstock.player.service;

import static com.dfkef.footballstock.player.domain.CompetitionType.DOMESTIC_LEAGUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogEntry;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogSyncResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class LeagueCatalogImporterTest {

    private static final Instant FETCHED_AT = Instant.parse("2026-09-21T15:30:00Z");
    private static final LocalDate UPLOAD_DATE = LocalDate.parse("2026-09-22");

    @TempDir
    Path tempDir;

    private CompetitionCatalogSync catalogSync;
    private CompetitionRepository competitionRepository;
    private LeagueStrengthSnapshotRepository snapshotRepository;
    private LeagueCatalogImporter importer;

    @BeforeEach
    void setUp() {
        catalogSync = mock(CompetitionCatalogSync.class);
        competitionRepository = mock(CompetitionRepository.class);
        snapshotRepository = mock(LeagueStrengthSnapshotRepository.class);
        importer = new LeagueCatalogImporter(
                catalogSync,
                competitionRepository,
                new LeagueStrengthCalculator(),
                snapshotRepository,
                Clock.fixed(FETCHED_AT, ZoneId.of("Asia/Seoul")));
    }

    @Test
    @SuppressWarnings("unchecked")
    void importsCatalogBeforeStrengthSnapshot() throws Exception {
        Path csv = writeCsv("""
                api_football_league_id,opta_rank,country,league_name,opta_overall_rating,players_statistics,fixtures_players_statistics
                39,1,England,Premier League,92.33129608,TRUE,TRUE
                78,2,Germany,Bundesliga,86.98990205,false,true
                """);
        CatalogSyncResult catalogResult = new CatalogSyncResult(2, 0, 0, List.of());
        when(catalogSync.sync(eq(Set.of(DOMESTIC_LEAGUE)), anyList()))
                .thenReturn(catalogResult);
        when(competitionRepository.findAllById(Set.of(39L, 78L)))
                .thenReturn(List.of(
                        competition(39L, "England", "Premier League", true, true),
                        competition(78L, "Germany", "Bundesliga", false, true)));
        when(snapshotRepository.findAllBySourceAndSourceAsOfDate("OPTA", UPLOAD_DATE))
                .thenReturn(List.of());

        var result = importer.importCatalog(csv);

        assertEquals(catalogResult, result.catalog());
        assertEquals(UPLOAD_DATE, result.sourceAsOfDate());
        assertEquals(2, result.strengthRows());

        ArgumentCaptor<List<CatalogEntry>> catalogCaptor = ArgumentCaptor.forClass(List.class);
        verify(catalogSync).sync(eq(Set.of(DOMESTIC_LEAGUE)), catalogCaptor.capture());
        assertEquals(false, catalogCaptor.getValue().stream()
                .filter(entry -> entry.leagueId() == 78L)
                .findFirst().orElseThrow().listingSupported());

        ArgumentCaptor<List<LeagueStrengthSnapshot>> snapshotCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(snapshotRepository).saveAll(snapshotCaptor.capture());
        LeagueStrengthSnapshot first = snapshotCaptor.getValue().stream()
                .filter(snapshot -> snapshot.getLeagueId() == 39L)
                .findFirst().orElseThrow();
        assertEquals(1, first.getLeagueRank());
        assertEquals(92_331L, first.getRawSourceScoreMilli());
        assertEquals(1_000L, first.getStrengthMultiplierMilli());
        assertEquals(FETCHED_AT, first.getFetchedAt());
        LeagueStrengthSnapshot second = snapshotCaptor.getValue().stream()
                .filter(snapshot -> snapshot.getLeagueId() == 78L).findFirst().orElseThrow();
        assertEquals(86_990L, second.getRawSourceScoreMilli());
        assertEquals(752L, second.getStrengthMultiplierMilli());
        var order = inOrder(catalogSync, snapshotRepository);
        order.verify(catalogSync).sync(eq(Set.of(DOMESTIC_LEAGUE)), anyList());
        order.verify(snapshotRepository).saveAll(anyList());
    }

    @Test
    void rejectsMissingCatalogRowsAfterSync() throws Exception {
        Path csv = writeCsv("""
                api_football_league_id,opta_rank,country,league_name,opta_overall_rating,players_statistics,fixtures_players_statistics
                39,1,England,Premier League,92.33129608,TRUE,TRUE
                """);
        when(catalogSync.sync(eq(Set.of(DOMESTIC_LEAGUE)), anyList()))
                .thenReturn(new CatalogSyncResult(1, 0, 0, List.of()));
        when(competitionRepository.findAllById(Set.of(39L))).thenReturn(List.of());

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> importer.importCatalog(csv));

        assertEquals(true, exception.getMessage().contains("missingLeagueIds=[39]"));
        verify(snapshotRepository, never()).saveAll(anyList());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void sameDaySnapshotCanOnlyBeReusedWithoutChangingItsValues(boolean changed) throws Exception {
        Path csv = writeCsv("""
                api_football_league_id,opta_rank,country,league_name,opta_overall_rating,players_statistics,fixtures_players_statistics
                39,1,England,Premier League,92.33129608,TRUE,TRUE
                """);
        when(catalogSync.sync(eq(Set.of(DOMESTIC_LEAGUE)), anyList()))
                .thenReturn(new CatalogSyncResult(0, 0, 0, List.of()));
        when(competitionRepository.findAllById(Set.of(39L))).thenReturn(List.of(
                competition(39L, "England", "Premier League", true, true)));
        when(snapshotRepository.findAllBySourceAndSourceAsOfDate("OPTA", UPLOAD_DATE)).thenReturn(List.of(
                LeagueStrengthSnapshot.builder().source("OPTA").leagueId(39L).sourceAsOfDate(UPLOAD_DATE)
                        .leagueRank(1).rawSourceScoreMilli(changed ? 92_000L : 92_331L)
                        .strengthMultiplierMilli(1_000L).fetchedAt(FETCHED_AT.minusSeconds(60)).build()));
        if (changed) {
            assertThrows(IllegalStateException.class, () -> importer.importCatalog(csv));
        } else {
            assertEquals(0, importer.importCatalog(csv).strengthRows());
        }
        verify(snapshotRepository, never()).saveAll(anyList());
    }

    private Path writeCsv(String content) throws Exception {
        Path csv = tempDir.resolve("leagues.csv");
        Files.writeString(csv, content);
        return csv;
    }

    private Competition competition(
            long leagueId,
            String country,
            String name,
            boolean listingSupported,
            boolean fixtureSupported
    ) {
        return Competition.builder()
                .apiFootballLeagueId(leagueId)
                .countryName(country)
                .name(name)
                .listingSupported(listingSupported)
                .fixtureSupported(fixtureSupported)
                .build();
    }
}
