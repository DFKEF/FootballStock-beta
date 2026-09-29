package com.dfkef.footballstock.feed.api;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.dto.AdminReplayRequest;
import com.dfkef.footballstock.feed.dto.AdminReplayResponse;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.provider.ReplayProvider;
import com.dfkef.footballstock.feed.service.ReplayBasedSyncService;
import com.dfkef.footballstock.feed.service.ReplayFixtureFileService;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class AdminReplayControllerTest {

    private final ReplayProvider replayProvider = mock(ReplayProvider.class);
    private final ReplayBasedSyncService replayBasedSyncService = mock(ReplayBasedSyncService.class);
    private final ReplayFixtureFileService replayFixtureFileService = mock(ReplayFixtureFileService.class);
    private final AdminReplayController controller = new AdminReplayController(
            replayProvider,
            replayBasedSyncService,
            replayFixtureFileService
    );

    @Test
    void listsReplayFiles() {
        List<AdminReplayResponse.File> expected = List.of();
        when(replayFixtureFileService.getFiles()).thenReturn(expected);

        assertSame(expected, controller.getFiles());
        verify(replayFixtureFileService).getFiles();
    }

    @Test
    void readsReplayStatus() {
        AdminReplayResponse.Status expected =
                new AdminReplayResponse.Status(10L, false, null, null, 0L, 0, 0);
        when(replayProvider.getStatus(10L)).thenReturn(expected);

        assertSame(expected, controller.getStatus(10L));
        verify(replayProvider).getStatus(10L);
    }

    @Test
    void uploadsReplayFileWithManualOdds() {
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1353180.json", "application/json", "{}".getBytes());
        AdminReplayRequest.Odds odds = new AdminReplayRequest.Odds(
                new BigDecimal("2.30"),
                new BigDecimal("3.60"),
                new BigDecimal("2.62")
        );
        when(replayFixtureFileService.upload(
                fixtureFile,
                new OddsQuote(2_300, 3_600, 2_620)
        )).thenReturn("1353180.json");

        String fileName = controller.uploadFixtureFile(fixtureFile, odds);

        assertEquals("1353180.json", fileName);
        verify(replayFixtureFileService).upload(
                fixtureFile,
                new OddsQuote(2_300, 3_600, 2_620)
        );
    }

}
