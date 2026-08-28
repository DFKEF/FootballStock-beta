package com.dfkef.footballstock.player.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.player.service.CompetitionImporter;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.OptaSnapshotImporter;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** {@link AdminPlayerController}의 운영 임포트 진입점 위임을 검증한다. */
class AdminPlayerControllerTest {

    private final ListingService listingService = mock(ListingService.class);
    private final CompetitionImporter competitionImporter = mock(CompetitionImporter.class);
    private final OptaSnapshotImporter optaSnapshotImporter = mock(OptaSnapshotImporter.class);
    private final AdminPlayerController controller = new AdminPlayerController(
            listingService,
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
    void importsOptaSnapshotFromServerPaths() {
        Path optaCsv = Path.of("data/opta.csv");
        Path crosswalkCsv = Path.of("data/crosswalk.csv");
        when(optaSnapshotImporter.importSnapshot(optaCsv, crosswalkCsv)).thenReturn(3);

        int importedCount = controller.importOptaSnapshot(
                optaCsv.toString(),
                crosswalkCsv.toString()
        );

        assertEquals(3, importedCount);
        verify(optaSnapshotImporter).importSnapshot(optaCsv, crosswalkCsv);
    }
}
