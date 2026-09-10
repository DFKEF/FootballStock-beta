package com.dfkef.footballstock.player.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.player.service.CompetitionImporter;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.ApiFootballPlayerStatsProvider;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.ManualListingService;
import com.dfkef.footballstock.player.service.OptaSnapshotImporter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** {@link AdminPlayerController}의 운영 임포트 진입점 위임을 검증한다. */
class AdminPlayerControllerTest {

    private final ListingService listingService = mock(ListingService.class);
    private final ManualListingService manualListingService = mock(ManualListingService.class);
    private final ApiFootballPlayerStatsProvider playerStatsProvider =
            mock(ApiFootballPlayerStatsProvider.class);
    private final ApiFootballListingDataProvider listingDataProvider =
            mock(ApiFootballListingDataProvider.class);
    private final CompetitionImporter competitionImporter = mock(CompetitionImporter.class);
    private final OptaSnapshotImporter optaSnapshotImporter = mock(OptaSnapshotImporter.class);
    private final AdminPlayerController controller = new AdminPlayerController(
            listingService,
            manualListingService,
            playerStatsProvider,
            listingDataProvider,
            competitionImporter,
            optaSnapshotImporter
    );

    @Test
    void importsCompetitions() {
        when(competitionImporter.importCompetitions()).thenReturn(7);

        int importedCount = controller.importCompetitions();

        assertEquals(7, importedCount);
        verify(competitionImporter).importCompetitions();
    }

    @Test
    void importsUploadedOptaSnapshot() {
        MockMultipartFile optaCsv = new MockMultipartFile(
                "optaCsv", "opta.csv", "text/csv", "opta".getBytes());
        MockMultipartFile crosswalkCsv = new MockMultipartFile(
                "approvedCrosswalkCsv", "crosswalk.csv", "text/csv", "crosswalk".getBytes());
        when(optaSnapshotImporter.importSnapshot(optaCsv, crosswalkCsv)).thenReturn(3);

        int importedCount = controller.importOptaSnapshot(optaCsv, crosswalkCsv);

        assertEquals(3, importedCount);
        verify(optaSnapshotImporter).importSnapshot(optaCsv, crosswalkCsv);
    }
}
