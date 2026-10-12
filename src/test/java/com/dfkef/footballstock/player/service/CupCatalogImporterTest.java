package com.dfkef.footballstock.player.service;

import static com.dfkef.footballstock.player.domain.CompetitionType.DOMESTIC_CUP_PRIMARY;
import static com.dfkef.footballstock.player.domain.CompetitionType.DOMESTIC_LEAGUE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogEntry;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogSyncResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockMultipartFile;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class CupCatalogImporterTest {

    @TempDir
    Path tempDir;

    @ParameterizedTest(name = "league={0}, type={1}")
    @CsvSource({"73, DOMESTIC_CUP_PRIMARY, Brazil, Copa Do Brasil", "531, UEFA_SUPER_CUP, World, UEFA Super Cup"})
    @SuppressWarnings("unchecked")
    void importsOnlyRequiredCupColumns(long leagueId, CompetitionType competitionType,
            String country, String cupName) throws Exception {
        Path csv = writeCsv("""
                api_football_league_id,competition_type,country_name,api_football_cup_name,players_statistics,fixtures_statistics,fixtures_players,coverage_last_update,source_url
                %d,%s,%s,%s,TRUE,FALSE,true,2026-09-01,https://example.com
                """.formatted(leagueId, competitionType, country, cupName));
        CompetitionCatalogSync catalogSync = mock(CompetitionCatalogSync.class);
        CatalogSyncResult expected = new CatalogSyncResult(1, 0, 0, List.of());
        when(catalogSync.sync(argThat(types -> !types.contains(DOMESTIC_LEAGUE)), anyList()))
                .thenReturn(expected);
        CupCatalogImporter importer = new CupCatalogImporter(catalogSync);

        CatalogSyncResult actual = importer.importCatalog(new MockMultipartFile("cupCsv", "cups.csv", "text/csv", Files.readAllBytes(csv)));

        assertEquals(expected, actual);
        ArgumentCaptor<Set<CompetitionType>> typeCaptor = ArgumentCaptor.forClass(Set.class);
        ArgumentCaptor<List<CatalogEntry>> entryCaptor = ArgumentCaptor.forClass(List.class);
        verify(catalogSync).sync(typeCaptor.capture(), entryCaptor.capture());
        assertEquals(false, typeCaptor.getValue().contains(DOMESTIC_LEAGUE));
        CatalogEntry entry = entryCaptor.getValue().getFirst();
        assertEquals(leagueId, entry.leagueId());
        assertEquals(cupName, entry.name());
        assertEquals(true, entry.listingSupported());
        assertEquals(true, entry.fixtureSupported());
        assertEquals(competitionType, entry.competitionType());
    }

    @Test
    void rejectsDomesticLeagueWithLineNumber() throws Exception {
        Path csv = writeCsv("""
                api_football_league_id,competition_type,country_name,api_football_cup_name,players_statistics,fixtures_players
                39,DOMESTIC_LEAGUE,England,Premier League,TRUE,TRUE
                """);
        CompetitionCatalogSync catalogSync = mock(CompetitionCatalogSync.class);
        CupCatalogImporter importer = new CupCatalogImporter(catalogSync);

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> importer.importCatalog(csv));

        assertEquals(true, exception.getMessage().endsWith(":2"));
        verifyNoInteractions(catalogSync);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "duplicate", "empty"})
    void rejectsInvalidCatalogBeforeSync(String variant) throws Exception {
        String header = "api_football_league_id,competition_type,country_name,api_football_cup_name,players_statistics,fixtures_players\n";
        String valid = "73,DOMESTIC_CUP_PRIMARY,Brazil,Copa,TRUE,TRUE\n";
        String rows = switch (variant) {
            case "unknown" -> "73,UNKNOWN,Brazil,Copa,TRUE,TRUE\n";
            case "duplicate" -> valid + valid;
            default -> "";
        };
        CompetitionCatalogSync sync = mock(CompetitionCatalogSync.class);
        var importer = new CupCatalogImporter(sync);
        Path csv = writeCsv(header + rows);
        assertThrows(IllegalStateException.class, () -> importer.importCatalog(csv));
        verifyNoInteractions(sync);
    }

    private Path writeCsv(String content) throws Exception {
        Path csv = tempDir.resolve("cups.csv");
        Files.writeString(csv, content);
        return csv;
    }
}
