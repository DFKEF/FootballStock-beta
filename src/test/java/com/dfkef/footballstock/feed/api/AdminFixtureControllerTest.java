package com.dfkef.footballstock.feed.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.provider.ManualMatchStatProvider;
import com.dfkef.footballstock.feed.provider.ManualMatchStatProvider.ManualStatSnapshot;
import com.dfkef.footballstock.feed.provider.ManualProvider;
import com.dfkef.footballstock.feed.provider.MatchStatProvider.StatLine;
import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.service.APIbasedSyncService;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.feed.service.FixtureRosterService.RosterEntry;
import com.dfkef.footballstock.feed.service.FixtureSettlementService;
import com.dfkef.footballstock.feed.service.FixtureSyncService.FixtureDraft;
import com.dfkef.footballstock.feed.service.ManualSyncService;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** {@link AdminFixtureController}가 관리자 입력을 기존 Provider·Service로 위임하는지 검증한다. */
class AdminFixtureControllerTest {

    private static final long FIXTURE_ID = 10L;
    private static final long EXTERNAL_PLAYER_ID = 20L;

    private final EventIngestService eventIngestService = mock(EventIngestService.class);
    private final ManualSyncService manualSyncService = mock(ManualSyncService.class);
    private final ManualProvider manualProvider = mock(ManualProvider.class);
    private final ManualMatchStatProvider manualMatchStatProvider = mock(ManualMatchStatProvider.class);
    private final FixtureRosterService fixtureRosterService = mock(FixtureRosterService.class);
    private final APIbasedSyncService apiBasedSyncService = mock(APIbasedSyncService.class);
    private final FixtureSettlementService fixtureSettlementService = mock(FixtureSettlementService.class);
    private final AdminFixtureController controller = new AdminFixtureController(
            eventIngestService,
            manualSyncService,
            manualProvider,
            manualMatchStatProvider,
            fixtureRosterService,
            apiBasedSyncService,
            fixtureSettlementService
    );

    @Test
    void delegatesManualEvent() {
        NormalizedEvent event = event(EventType.GOAL);

        controller.postEvent(FIXTURE_ID, event);

        verify(manualProvider).submitEvent(FIXTURE_ID, event);
    }

    @Test
    void delegatesManualNews() {
        NormalizedEvent event = event(EventType.INJURY);

        controller.postNews(EXTERNAL_PLAYER_ID, event);

        verify(manualProvider).submitNews(EXTERNAL_PLAYER_ID, event);
    }

    @Test
    void delegatesManualStats() {
        List<StatLine> statLineList = List.of(new StatLine(
                EXTERNAL_PLAYER_ID, 30L, 90, 1, 0, 8_000, 0, MatchSide.HOME
        ));

        ManualStatSnapshot snapshot = new ManualStatSnapshot("manual-10-rating-001", statLineList);

        controller.postStats(FIXTURE_ID, snapshot);

        verify(manualMatchStatProvider).submitStats(FIXTURE_ID, snapshot);
    }

    @Test
    void delegatesManualRoster() {
        List<RosterEntry> entryList = List.of(new RosterEntry(
                EXTERNAL_PLAYER_ID, 30L, MatchSide.HOME
        ));

        controller.postRoster(FIXTURE_ID, entryList);

        verify(fixtureRosterService).register(FIXTURE_ID, entryList);
    }

    @Test
    void delegatesApiFootballFixtureRegistration() {
        FixtureDraft draft = new FixtureDraft(
                "12345",
                "Premier League",
                "Arsenal",
                "Chelsea",
                Instant.parse("2026-08-21T10:00:00Z")
        );
        when(apiBasedSyncService.registerFixture(draft)).thenReturn(FIXTURE_ID);

        long fixtureId = controller.registerApiFootballFixture(draft);

        assertEquals(FIXTURE_ID, fixtureId);
        verify(apiBasedSyncService).registerFixture(draft);
    }

    @Test
    void delegatesSettlementHold() {
        controller.holdSettlement(FIXTURE_ID);

        verify(fixtureSettlementService).holdSettlement(FIXTURE_ID);
    }

    @Test
    void delegatesSettlementHoldRelease() {
        controller.releaseSettlementHold(FIXTURE_ID);

        verify(fixtureSettlementService).releaseSettlementHold(FIXTURE_ID);
    }

    private NormalizedEvent event(EventType eventType) {
        return new NormalizedEvent(
                null,
                "manual-event-1",
                null,
                EXTERNAL_PLAYER_ID,
                null,
                "Player",
                eventType,
                null,
                null
        );
    }
}
