package com.dfkef.footballstock.player.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.mockito.Mockito.verifyNoInteractions;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.market.service.MarketQueryService;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.ApiFootballPlayerStatsProvider;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogSyncResult;
import com.dfkef.footballstock.player.service.CupCatalogImporter;
import com.dfkef.footballstock.player.service.LeagueCatalogImporter;
import com.dfkef.footballstock.player.service.LeagueCatalogImporter.LeagueImportResult;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.ManualListingService;
import com.dfkef.footballstock.player.service.PlayerService;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.multipart.MultipartFile;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;

/** {@link AdminPlayerController}의 운영 임포트 진입점 위임을 검증한다. */
class AdminPlayerControllerTest {

    @Test
    void exposesCurrentClubCandidates() throws Exception {
        when(listingDataProvider.fetchCurrentClubCandidates(276L)).thenReturn(
                new AdminPlayerResponse.CurrentClubCandidates(276L, null, true,
                        List.of(new AdminPlayerResponse.CurrentClubCandidate(50L, "Club", "FW", "photo", List.of(39L))),
                        List.of()));
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/api/admin/players/current-club-candidates")
                        .param("externalPlayerId", "276"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.externalPlayerId").value(276))
                .andExpect(jsonPath("$.requiresSelection").value(true))
                .andExpect(jsonPath("$.candidates[0].externalTeamId").value(50))
                .andExpect(jsonPath("$.candidates[0].supportedLeagueIds[0]").value(39))
                .andExpect(jsonPath("$.transfers").isEmpty());
        verify(listingDataProvider).fetchCurrentClubCandidates(276L);
    }

    @Test
    void acceptsAdministratorClubSelection() throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(patch("/api/admin/players/42/current-club")
                        .param("externalTeamId", "50"))
                .andExpect(status().isNoContent());
        verify(listingService).changeCurrentClub(42L, 50L, listingDataProvider);
    }

    @Test
    void passesAdministratorSelectionToProfileAndListing() throws Exception {
        ListingRequest request = new ListingRequest(276L, "Player", "photo", "Club", "FW", 505, 50L);
        when(listingService.getListingRequest(276L, 505, 50L, listingDataProvider)).thenReturn(request);
        when(listingService.listPlayer(request, playerStatsProvider, listingDataProvider))
                .thenReturn(new AdminPlayerResponse.ListingResult(42L, List.of()));
        org.springframework.test.web.servlet.MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();

        mvc.perform(post("/api/admin/players/list-player/get-profile")
                        .param("playerId", "276").param("marketValueEurK", "505").param("selectedTeamId", "50"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.selectedTeamId").value(50));
        mvc.perform(post("/api/admin/players/list-player")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                                 "team":"Club","position":"FW","marketValueEurK":505,"selectedTeamId":50}
                                """))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.playerId").value(42));
        verify(listingService).getListingRequest(276L, 505, 50L, listingDataProvider);
        verify(listingService).listPlayer(request, playerStatsProvider, listingDataProvider);
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void rejectsNonPositiveAdministratorSelection(long selectedTeamId) throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/api/admin/players/list-player")
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                                 "team":"Club","position":"FW","marketValueEurK":505,"selectedTeamId":%d}
                                """.formatted(selectedTeamId)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(listingService);
    }

    @Test
    void listingReturnsCreatedObjectWithWarnings() throws Exception {
        when(listingService.listPlayer(
                any(ListingRequest.class),
                eq(playerStatsProvider),
                eq(listingDataProvider)))
                .thenReturn(new AdminPlayerResponse.ListingResult(42L, List.of(
                        new AdminPlayerResponse.ListingWarning(2024, 45L,
                                "분류되지 않은 대회라 상장 계산에서 제외했습니다."))));
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/api/admin/players/list-player")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                                 "team":"Team","position":"FW","marketValueEurK":505}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.playerId").value(42))
                .andExpect(jsonPath("$.warnings[0].seasonYear").value(2024))
                .andExpect(jsonPath("$.warnings[0].competitionId").value(45));
    }

    @Test
    void manualListingReturnsCreatedObjectWithEmptyWarnings() throws Exception {
        when(manualListingService.listPlayer(
                any(ManualListingRequest.class),
                any())).thenReturn(new AdminPlayerResponse.ListingResult(42L, List.of()));
        MockMultipartFile request = new MockMultipartFile("request", "", "application/json", """
                {"listingRequest":{"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                 "team":"Team","position":"FW","marketValueEurK":505},
                 "seasonStats":[{"seasonYear":2024,"stats":[{"teamId":50,"leagueId":39,
                 "appearances":1,"lineups":1,"goals":0,"assists":0,"avgRatingMilli":7000,
                 "redCards":0,"minutes":90}]}],
                 "teams":[{"apiFootballTeamId":50,"name":"Team","national":false}],
                 "transfers":[],"seasonCalendars":[{"seasonYear":2024,"competitions":[
                 {"leagueId":39,"startDate":"2024-08-01","endDate":"2025-05-31"}]}]}
                """.getBytes(StandardCharsets.UTF_8));
        MockMultipartFile fixtures = new MockMultipartFile(
                "teamSeasonFixturesCsv", "fixtures.csv", "text/csv", "fixture".getBytes());
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(multipart("/api/admin/players/list-player/manual").file(request).file(fixtures))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.playerId").value(42))
                .andExpect(jsonPath("$.warnings").isEmpty());
        ArgumentCaptor<ManualListingRequest> data = ArgumentCaptor.forClass(ManualListingRequest.class);
        ArgumentCaptor<MultipartFile> file = ArgumentCaptor.forClass(MultipartFile.class);
        verify(manualListingService).listPlayer(data.capture(), file.capture());
        assertEquals(276L, data.getValue().listingRequest().externalPlayerId());
        assertEquals(505, data.getValue().listingRequest().marketValueEurK());
        assertEquals("fixtures.csv", file.getValue().getOriginalFilename());
        assertEquals("fixture", new String(file.getValue().getBytes(), StandardCharsets.UTF_8));
    }

    @Test
    void profileAcceptsKParameter() throws Exception {
        ListingRequest request = new ListingRequest(
                276L, "Player", "photo", "Team", "FW", 505);
        when(listingService.getListingRequest(276L, 505, listingDataProvider)).thenReturn(request);

        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/api/admin/players/list-player/get-profile")
                        .param("playerId", "276").param("marketValueEurK", "505"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.marketValueEurK").value(505))
                .andExpect(jsonPath("$.marketValueEurM").doesNotExist());

        verify(listingService).getListingRequest(276L, 505, listingDataProvider);
    }

    @Test
    void profileRejectsValueBelowTenK() throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/api/admin/players/list-player/get-profile")
                        .param("playerId", "276").param("marketValueEurK", "9"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(listingService);
    }

    @Test
    void listingRejectsMissingKBodyValue() throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/api/admin/players/list-player")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                                 "team":"Team","position":"FW"}
                                """))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(listingService);
    }

    @ParameterizedTest
    @ValueSource(ints = {9, 0, -1})
    void previewAndListingRejectBodyValueBelowTenK(int marketValueEurK) throws Exception {
        String request = """
                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                 "team":"Team","position":"FW","marketValueEurK":%d}
                """.formatted(marketValueEurK);

        for (String path : List.of("/list-player/preview", "/list-player")) {
            MockMvcBuilders.standaloneSetup(controller).build()
                    .perform(post("/api/admin/players" + path)
                            .contentType(MediaType.APPLICATION_JSON).content(request))
                    .andExpect(status().isBadRequest());
        }

        verifyNoInteractions(listingService);
    }

    private final ListingService listingService = mock(ListingService.class);
    private final ManualListingService manualListingService = mock(ManualListingService.class);
    private final ApiFootballPlayerStatsProvider playerStatsProvider =
            mock(ApiFootballPlayerStatsProvider.class);
    private final ApiFootballListingDataProvider listingDataProvider =
            mock(ApiFootballListingDataProvider.class);
    private final CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
    private final LeagueCatalogImporter leagueCatalogImporter = mock(LeagueCatalogImporter.class);
    private final CupCatalogImporter cupCatalogImporter = mock(CupCatalogImporter.class);
    private final PlayerService playerService = mock(PlayerService.class);
    private final MarketQueryService marketQueryService = mock(MarketQueryService.class);
    private final AccountTransactionService accountTransactionService = mock(AccountTransactionService.class);
    private final AdminPlayerController controller = new AdminPlayerController(
            listingService,
            manualListingService,
            playerStatsProvider,
            listingDataProvider,
            competitionRepository,
            leagueCatalogImporter,
            cupCatalogImporter,
            playerService,
            marketQueryService,
            accountTransactionService
    );

    @Test
    void importsUploadedLeagueCatalog() throws Exception {
        MockMultipartFile leagueCsv = new MockMultipartFile(
                "leagueCsv", "leagues.csv", "text/csv", "league".getBytes(StandardCharsets.UTF_8));
        when(leagueCatalogImporter.importCatalog(any(MultipartFile.class))).thenReturn(
                new LeagueImportResult(new CatalogSyncResult(2, 1, 0, List.of()),
                        LocalDate.of(2026, 9, 1), 3));
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(multipart("/api/admin/players/imports/leagues").file(leagueCsv))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceAsOfDate").value("2026-09-01"))
                .andExpect(jsonPath("$.strengthRows").value(3))
                .andExpect(jsonPath("$.catalog.added").value(2));
        ArgumentCaptor<MultipartFile> file = ArgumentCaptor.forClass(MultipartFile.class);
        verify(leagueCatalogImporter).importCatalog(file.capture());
        assertEquals("leagues.csv", file.getValue().getOriginalFilename());
        assertEquals("league", new String(file.getValue().getBytes(), StandardCharsets.UTF_8));
    }

    @Test
    void importsUploadedCupCatalog() throws Exception {
        MockMultipartFile cupCsv = new MockMultipartFile(
                "cupCsv", "cups.csv", "text/csv", "cup".getBytes(StandardCharsets.UTF_8));
        when(cupCatalogImporter.importCatalog(any(MultipartFile.class)))
                .thenReturn(new CatalogSyncResult(1, 2, 3, List.of(39L)));
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(multipart("/api/admin/players/imports/cups").file(cupCsv))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.added").value(1))
                .andExpect(jsonPath("$.updated").value(2))
                .andExpect(jsonPath("$.deleted").value(3))
                .andExpect(jsonPath("$.keptLeagueIds[0]").value(39));
        ArgumentCaptor<MultipartFile> file = ArgumentCaptor.forClass(MultipartFile.class);
        verify(cupCatalogImporter).importCatalog(file.capture());
        assertEquals("cups.csv", file.getValue().getOriginalFilename());
        assertEquals("cup", new String(file.getValue().getBytes(), StandardCharsets.UTF_8));
    }

    @ParameterizedTest
    @ValueSource(strings = {"leagues", "cups"})
    void rejectsMissingCatalogUploadPart(String catalog) throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(multipart("/api/admin/players/imports/" + catalog))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(leagueCatalogImporter, cupCatalogImporter);
    }

    @Test
    void readsImportStatus() throws Exception {
        LocalDate latestDate = LocalDate.of(2026, 9, 1);
        when(competitionRepository.count()).thenReturn(12L);
        when(leagueCatalogImporter.latestSnapshotDate()).thenReturn(latestDate);
        when(leagueCatalogImporter.countSnapshots(latestDate)).thenReturn(8L);

        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/api/admin/players/imports/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.competitionCount").value(12))
                .andExpect(jsonPath("$.latestStrengthAsOfDate").value("2026-09-01"))
                .andExpect(jsonPath("$.latestStrengthCount").value(8));
    }

    @Test
    void changesTradingStatus() throws Exception {
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(patch("/api/admin/players/42/trading-status")
                        .param("value", "SUSPENDED").param("reason", "자료 확인 중"))
                .andExpect(status().isOk());
        verify(listingService).changeTradingStatus(42L, "SUSPENDED", "자료 확인 중");
    }

    @Test
    void combinesAdminPlayerMetrics() throws Exception {
        PlayerResponse player = mock(PlayerResponse.class);
        when(player.id()).thenReturn(42L);
        when(playerService.getAdminPlayerInfo()).thenReturn(List.of(
                new AdminPlayerResponse.PlayerInfo(player, 276L, "HIGH")));
        when(marketQueryService.getTodayVolumes(List.of(42L))).thenReturn(Map.of(42L, 18L));
        when(accountTransactionService.getTreasuryShares(List.of(42L))).thenReturn(Map.of(42L, 7_000L));

        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(get("/api/admin/players"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].todayVolume").value(18))
                .andExpect(jsonPath("$[0].treasuryShares").value(7000))
                .andExpect(jsonPath("$[0].botIntensity").value("HIGH"))
                .andExpect(jsonPath("$[0].externalPlayerId").value(276));
    }

    @Test
    void previewsListing() throws Exception {
        when(listingService.previewListing(any(ListingRequest.class), eq(playerStatsProvider), eq(listingDataProvider)))
                .thenReturn(new AdminPlayerResponse.ListingPreview(10_000L, 4_000L, 20_000L,
                        10_000L, true, List.of(new AdminPlayerResponse.Check("LISTING_VALUES",
                        com.dfkef.footballstock.player.domain.ListingCheckStatus.PASSED, "")),
                        List.of(), "API_FOOTBALL", "OPTA", LocalDate.of(2026, 9, 1), List.of()));
        MockMvcBuilders.standaloneSetup(controller).build()
                .perform(post("/api/admin/players/list-player/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                                 "team":"Team","position":"FW","marketValueEurK":200000}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.es0BaselineMilli").value(10000))
                .andExpect(jsonPath("$.checks[0].status").value("PASSED"))
                .andExpect(jsonPath("$.warnings").isEmpty());
        ArgumentCaptor<ListingRequest> request = ArgumentCaptor.forClass(ListingRequest.class);
        verify(listingService).previewListing(request.capture(), eq(playerStatsProvider), eq(listingDataProvider));
        assertEquals(200_000, request.getValue().marketValueEurK());
    }

}
