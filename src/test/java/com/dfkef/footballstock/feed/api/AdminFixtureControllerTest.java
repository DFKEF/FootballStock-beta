package com.dfkef.footballstock.feed.api;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest.PlayerSelection;
import com.dfkef.footballstock.feed.dto.FixtureResponse.DividendPlayer;
import com.dfkef.footballstock.economy.service.DividendService;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** 관리자 경기·수기 피드의 HTTP 바인딩과 응답을 검증한다. Security 필터의 권한 검증은 포함하지 않는다. */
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
    private final DividendService dividendService = mock(DividendService.class);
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
    private final FixtureController fixtureController = new FixtureController(dividendService);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(controller, manualFeedController, fixtureController).build();

    @Test
    void acceptsManualEventJsonAtFixturePath() throws Exception {
        NormalizedEvent event = event(EventType.GOAL);

        mvc.perform(post("/api/admin/manual/fixtures/10/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalEventId":"manual-event-1","externalPlayerId":20,
                                 "playerName":"Player","eventType":"GOAL"}
                                """))
                .andExpect(status().isOk()).andExpect(content().string(""));

        verify(manualProvider).submitEvent(FIXTURE_ID, event);
    }

    @Test
    void acceptsManualNewsJsonAtPlayerPath() throws Exception {
        NormalizedEvent event = event(EventType.INJURY);

        mvc.perform(post("/api/admin/manual/players/20/news")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalEventId":"manual-event-1","externalPlayerId":20,
                                 "playerName":"Player","eventType":"INJURY"}
                                """))
                .andExpect(status().isOk()).andExpect(content().string(""));

        verify(manualProvider).submitNews(EXTERNAL_PLAYER_ID, event);
    }

    @Test
    void acceptsManualStatSnapshotJsonWithExplicitKey() throws Exception {
        List<StatLine> statLineList = List.of(new StatLine(
                EXTERNAL_PLAYER_ID, 30L, 90, 1, 0, 8_000, 0, MatchSide.HOME
        ));

        ManualStatSnapshot snapshot = new ManualStatSnapshot("manual-10-rating-001", statLineList);

        mvc.perform(post("/api/admin/manual/fixtures/10/stats")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"ratingSnapshotId":"manual-10-rating-001","statLineList":[{
                                  "externalPlayerId":20,"externalTeamId":30,"minutes":90,"goals":1,
                                  "assists":0,"ratingMilli":8000,"redCards":0,"teamSide":"HOME"}]}
                                """))
                .andExpect(status().isOk()).andExpect(content().string(""));

        verify(manualMatchStatProvider).submitStats(FIXTURE_ID, snapshot);
    }

    @Test
    void acceptsManualRosterJsonWithExternalIdsAndSide() throws Exception {
        List<RosterEntry> entryList = List.of(new RosterEntry(
                EXTERNAL_PLAYER_ID, 30L, MatchSide.HOME
        ));

        mvc.perform(post("/api/admin/manual/fixtures/10/roster")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                [{"externalPlayerId":20,"externalTeamId":30,"teamSide":"HOME"}]
                                """))
                .andExpect(status().isOk()).andExpect(content().string(""));

        verify(fixtureRosterService).registerManual(FIXTURE_ID, entryList);
    }

    @Test
    void registersApiFixtureFromJsonAndReturnsNumericId() throws Exception {
        ApiFootballFixtureRegisterRequest request = new ApiFootballFixtureRegisterRequest(
                "12345",
                List.of(new PlayerSelection(EXTERNAL_PLAYER_ID, MatchSide.HOME))
        );
        when(apiBasedSyncService.registerFixture(request)).thenReturn(FIXTURE_ID);

        mvc.perform(post("/api/admin/fixtures/register/api")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalFixtureId":"12345","playerList":[
                                  {"externalPlayerId":20,"teamSide":"HOME"}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string("10"));
        verify(apiBasedSyncService).registerFixture(request);
    }

    @Test
    void holdsSettlementThroughPostAndReturnsEmptyBody() throws Exception {
        mvc.perform(post("/api/admin/fixtures/10/settlement-hold"))
                .andExpect(status().isOk()).andExpect(content().string(""));

        verify(fixtureSettlementService).holdSettlement(FIXTURE_ID);
    }

    @Test
    void releasesSettlementHoldThroughDeleteAndReturnsEmptyBody() throws Exception {
        mvc.perform(delete("/api/admin/fixtures/10/settlement-hold"))
                .andExpect(status().isOk()).andExpect(content().string(""));

        verify(fixtureSettlementService).releaseSettlementHold(FIXTURE_ID);
    }

    @Test
    void returnsRosterPlayerFieldsAsJson() throws Exception {
        List<com.dfkef.footballstock.feed.dto.AdminFixtureResponse.RosterPlayer> roster = List.of(
                new com.dfkef.footballstock.feed.dto.AdminFixtureResponse.RosterPlayer(
                        7L, EXTERNAL_PLAYER_ID, "Player", MatchSide.HOME, 30L));
        when(fixtureRosterService.findRosterDetails(FIXTURE_ID)).thenReturn(roster);

        mvc.perform(get("/api/admin/fixtures/10/roster"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].playerId").value(7))
                .andExpect(jsonPath("$[0].externalPlayerId").value(20))
                .andExpect(jsonPath("$[0].playerName").value("Player"))
                .andExpect(jsonPath("$[0].teamSide").value("HOME"))
                .andExpect(jsonPath("$[0].externalTeamId").value(30));
        verify(fixtureRosterService).findRosterDetails(FIXTURE_ID);
    }

    @ParameterizedTest
    @EnumSource(value = FixtureStatus.class,
            names = {"FINISHED", "SETTLEMENT_HELD", "SETTLEMENT_CANCELED", "SETTLED"})
    void returnsDividendPreviewStateSettlementTimeAndNullableEstimateAsJson(
            FixtureStatus fixtureStatus
    ) throws Exception {
        // 서비스가 만든 응답의 HTTP 직렬화를 검증하며 배당 계산·DB 조회는 포함하지 않는다.
        Instant settledAt = fixtureStatus == FixtureStatus.SETTLED
                ? Instant.parse("2026-10-11T14:15:16.123Z") : null;
        DividendPlayer zeroRating = new DividendPlayer(
                7L, "Player", MatchSide.HOME, 90, 0, 0, 0, 0,
                0L, 2_000L, 1_000L, 0L, fixtureStatus, settledAt);
        DividendPlayer missingStats = new DividendPlayer(
                8L, "Missing", MatchSide.AWAY, null, null, null, null, null,
                null, 2_000L, null, null, fixtureStatus, settledAt);
        when(dividendService.getFixtureDividends(FIXTURE_ID))
                .thenReturn(List.of(zeroRating, missingStats));

        mvc.perform(get("/api/fixtures/10/dividend"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].playerId").value(7))
                .andExpect(jsonPath("$[0].playerName").value("Player"))
                .andExpect(jsonPath("$[0].teamSide").value("HOME"))
                .andExpect(jsonPath("$[0].minutes").value(90))
                .andExpect(jsonPath("$[0].goals").value(0))
                .andExpect(jsonPath("$[0].assists").value(0))
                .andExpect(jsonPath("$[0].ratingMilli").value(0))
                .andExpect(jsonPath("$[0].redCards").value(0))
                .andExpect(jsonPath("$[0].statScoreMilli").value(0))
                .andExpect(jsonPath("$[0].dividendUnit").value(2_000))
                .andExpect(jsonPath("$[0].difficultyWeightMilli").value(1_000))
                .andExpect(jsonPath("$[0].perShareAmountUnit").value(0))
                .andExpect(jsonPath("$[0].fixtureStatus").value(fixtureStatus.name()))
                .andExpect(jsonPath("$[0].settledAt").hasJsonPath())
                .andExpect(jsonPath("$[0].settledAt").value(
                        settledAt == null ? nullValue() : org.hamcrest.Matchers.is(settledAt.toString())))
                .andExpect(jsonPath("$[1].playerId").value(8))
                .andExpect(jsonPath("$[1].playerName").value("Missing"))
                .andExpect(jsonPath("$[1].teamSide").value("AWAY"))
                .andExpect(jsonPath("$[1].dividendUnit").value(2_000))
                .andExpect(jsonPath("$[1].fixtureStatus").value(fixtureStatus.name()))
                .andExpect(jsonPath("$[1].minutes").hasJsonPath())
                .andExpect(jsonPath("$[1].minutes").value(nullValue()))
                .andExpect(jsonPath("$[1].goals").hasJsonPath())
                .andExpect(jsonPath("$[1].goals").value(nullValue()))
                .andExpect(jsonPath("$[1].assists").hasJsonPath())
                .andExpect(jsonPath("$[1].assists").value(nullValue()))
                .andExpect(jsonPath("$[1].ratingMilli").hasJsonPath())
                .andExpect(jsonPath("$[1].ratingMilli").value(nullValue()))
                .andExpect(jsonPath("$[1].redCards").hasJsonPath())
                .andExpect(jsonPath("$[1].redCards").value(nullValue()))
                .andExpect(jsonPath("$[1].statScoreMilli").hasJsonPath())
                .andExpect(jsonPath("$[1].statScoreMilli").value(nullValue()))
                .andExpect(jsonPath("$[1].difficultyWeightMilli").hasJsonPath())
                .andExpect(jsonPath("$[1].difficultyWeightMilli").value(nullValue()))
                .andExpect(jsonPath("$[1].perShareAmountUnit").hasJsonPath())
                .andExpect(jsonPath("$[1].perShareAmountUnit").value(nullValue()))
                .andExpect(jsonPath("$[1].settledAt").hasJsonPath())
                .andExpect(jsonPath("$[1].settledAt").value(
                        settledAt == null ? nullValue() : org.hamcrest.Matchers.is(settledAt.toString())));
        verify(dividendService).getFixtureDividends(FIXTURE_ID);
    }

    @Test
    void listsAdminFixturesWithRequestedFields() throws Exception {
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
        when(fixtureRepository.findAllByStatusPriority()).thenReturn(List.of(fixture));

        mvc.perform(get("/api/admin/fixtures"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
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
        verify(fixtureRepository).findAllByStatusPriority();
    }

    @Test
    void cancelsSettlementThroughPostAndReturnsEmptyBody() throws Exception {
        mvc.perform(post("/api/admin/fixtures/10/settlement-cancel"))
                .andExpect(status().isOk()).andExpect(content().string(""));

        verify(fixtureSettlementService).cancelSettlement(FIXTURE_ID);
    }

    @Test
    void rejectsUnknownEventTypeBeforeProviderInvocation() throws Exception {
        mvc.perform(post("/api/admin/manual/fixtures/10/events")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalEventId":"manual-event-1","eventType":"UNSUPPORTED"}
                                """))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(manualProvider);
    }

    @Test
    void rejectsMissingRegistrationBodyBeforeServiceInvocation() throws Exception {
        mvc.perform(post("/api/admin/fixtures/register/api").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(apiBasedSyncService);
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
