package com.dfkef.footballstock.feed.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest.PlayerSelection;
import com.dfkef.footballstock.feed.provider.ManualFixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.ManualMatchStatProvider;
import com.dfkef.footballstock.feed.provider.dto.ManualStatSnapshot;
import com.dfkef.footballstock.feed.provider.ManualProvider;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.feed.service.APIbasedSyncService;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.feed.service.FixtureSaveService;
import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.feed.service.FixtureSettlementService;
import com.dfkef.footballstock.feed.service.ManualSyncService;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Sort;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 관리자 경기·수기 피드 Controller가 기존 Provider·Service로 위임하는지 검증한다. */
class AdminFixtureControllerTest {

    private static final long FIXTURE_ID = 10L;
    private static final long EXTERNAL_PLAYER_ID = 20L;

    private final EventIngestService eventIngestService = mock(EventIngestService.class);
    private final ManualSyncService manualSyncService = mock(ManualSyncService.class);
    private final FixtureSaveService fixtureSaveService = mock(FixtureSaveService.class);
    private final ManualProvider manualProvider = mock(ManualProvider.class);
    private final ManualMatchStatProvider manualMatchStatProvider = mock(ManualMatchStatProvider.class);
    private final FixtureRosterService fixtureRosterService = mock(FixtureRosterService.class);
    private final APIbasedSyncService apiBasedSyncService = mock(APIbasedSyncService.class);
    private final FixtureSettlementService fixtureSettlementService = mock(FixtureSettlementService.class);
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final AdminFixtureController controller = new AdminFixtureController(
            manualSyncService,
            apiBasedSyncService,
            fixtureSettlementService,
            fixtureRosterService,
            fixtureRepository
    );
    private final AdminManualFeedController manualFeedController = new AdminManualFeedController(
            manualProvider,
            fixtureSaveService,
            new ManualFixtureOddsProvider(),
            manualMatchStatProvider,
            fixtureRosterService,
            eventIngestService
    );

    @Test
    void delegatesManualEvent() {
        NormalizedEvent event = event(EventType.GOAL);

        manualFeedController.submitFixtureEvent(FIXTURE_ID, event);

        verify(manualProvider).submitEvent(FIXTURE_ID, event);
    }

    @Test
    void delegatesManualNews() {
        NormalizedEvent event = event(EventType.INJURY);

        manualFeedController.submitPlayerNews(EXTERNAL_PLAYER_ID, event);

        verify(manualProvider).submitNews(EXTERNAL_PLAYER_ID, event);
    }

    @Test
    void delegatesManualStats() {
        List<StatLine> statLineList = List.of(new StatLine(
                EXTERNAL_PLAYER_ID, 30L, 90, 1, 0, 8_000, 0, MatchSide.HOME
        ));

        ManualStatSnapshot snapshot = new ManualStatSnapshot("manual-10-rating-001", statLineList);

        manualFeedController.submitFixtureStats(FIXTURE_ID, snapshot);

        verify(manualMatchStatProvider).submitStats(FIXTURE_ID, snapshot);
    }

    @Test
    void delegatesManualRoster() {
        List<RosterEntry> entryList = List.of(new RosterEntry(
                EXTERNAL_PLAYER_ID, 30L, MatchSide.HOME
        ));

        manualFeedController.registerFixtureRoster(FIXTURE_ID, entryList);

        verify(fixtureRosterService).registerManual(FIXTURE_ID, entryList);
    }

    @Test
    void delegatesApiFootballFixtureRegistration() {
        ApiFootballFixtureRegisterRequest request = new ApiFootballFixtureRegisterRequest(
                "12345",
                List.of(new PlayerSelection(EXTERNAL_PLAYER_ID, MatchSide.HOME))
        );
        when(apiBasedSyncService.registerFixture(request)).thenReturn(FIXTURE_ID);

        long fixtureId = controller.registerApiFootballFixture(request);

        assertEquals(FIXTURE_ID, fixtureId);
        verify(apiBasedSyncService).registerFixture(request);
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

    @Test
    void delegatesRosterLookup() {
        List<com.dfkef.footballstock.feed.dto.AdminFixtureResponse.RosterPlayer> roster = List.of();
        when(fixtureRosterService.findRosterDetails(FIXTURE_ID)).thenReturn(roster);

        assertEquals(roster, controller.getRoster(FIXTURE_ID));
        verify(fixtureRosterService).findRosterDetails(FIXTURE_ID);
    }

    @Test
    void listsAdminFixturesWithRequestedFieldsInKickoffOrder() throws Exception {
        Fixture fixture = mock(Fixture.class);
        Instant kickoffAt = Instant.parse("2026-09-24T12:00:00Z");
        when(fixture.getId()).thenReturn(10L);
        when(fixture.getProvider()).thenReturn("REPLAY");
        when(fixture.getExternalFixtureId()).thenReturn("1224064");
        when(fixture.getCompetition()).thenReturn("Bundesliga");
        when(fixture.getHomeTeam()).thenReturn("FC St. Pauli");
        when(fixture.getAwayTeam()).thenReturn("Bayern München");
        when(fixture.getKickoffAt()).thenReturn(kickoffAt);
        when(fixture.getStatus()).thenReturn(FixtureStatus.SCHEDULED);
        when(fixture.getHomeWinOddsMilli()).thenReturn(13_000L);
        when(fixture.getDrawOddsMilli()).thenReturn(7_000L);
        when(fixture.getAwayWinOddsMilli()).thenReturn(1_200L);
        when(fixtureRepository.findAll(Sort.by("kickoffAt", "id"))).thenReturn(List.of(fixture));

        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/api/admin/fixtures"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(10))
                .andExpect(jsonPath("$[0].provider").value("REPLAY"))
                .andExpect(jsonPath("$[0].externalFixtureId").value("1224064"))
                .andExpect(jsonPath("$[0].competition").value("Bundesliga"))
                .andExpect(jsonPath("$[0].homeTeam").value("FC St. Pauli"))
                .andExpect(jsonPath("$[0].awayTeam").value("Bayern München"))
                .andExpect(jsonPath("$[0].kickoffAt").exists())
                .andExpect(jsonPath("$[0].status").value("SCHEDULED"))
                .andExpect(jsonPath("$[0].homeWinOddsMilli").value(13_000))
                .andExpect(jsonPath("$[0].drawOddsMilli").value(7_000))
                .andExpect(jsonPath("$[0].awayWinOddsMilli").value(1_200));
        verify(fixtureRepository).findAll(Sort.by("kickoffAt", "id"));
    }

    @Test
    void delegatesSettlementCancel() {
        controller.cancelSettlement(FIXTURE_ID);

        verify(fixtureSettlementService).cancelSettlement(FIXTURE_ID);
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
