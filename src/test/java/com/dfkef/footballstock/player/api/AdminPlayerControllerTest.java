package com.dfkef.footballstock.player.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.hamcrest.Matchers.nullValue;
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
import com.dfkef.footballstock.global.auth.JwtAuthFilter;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.global.config.SecurityConfig;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.global.error.GlobalExceptionHandler;
import com.dfkef.footballstock.market.service.MarketQueryService;
import com.dfkef.footballstock.player.domain.ListingStatAction;
import com.dfkef.footballstock.player.domain.ListingStatReviewReason;
import com.dfkef.footballstock.player.domain.ListingStatReviewResolution;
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
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import jakarta.servlet.Filter;
import java.time.Instant;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.multipart.MultipartFile;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.http.MediaType;

/** {@link AdminPlayerController}의 요청 바인딩·응답·오류·보안 계약과 운영 임포트 위임을 검증한다. */
class AdminPlayerControllerTest {

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"statDecisions\":null", ",\"statDecisions\":[]"})
    void allListingEndpointsAcceptLegacyJsonWithoutDecisions(String decisionsJson) throws Exception {
        // 기존 JSON 요청이 세 진입점에서 같은 빈 선택 목록으로 바인딩되는지 확인한다.
        stubListingResponses(listingService, manualListingService, List.of());
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String request = listingJson(decisionsJson);
        for (String endpoint : List.of("", "/preview", "/manual")) {
            mvc.perform(listingHttpRequest(endpoint, request))
                    .andExpect(status().is(endpoint.equals("/preview") ? 200 : 201))
                    .andExpect(jsonPath("$.statReviews").isArray())
                    .andExpect(jsonPath("$.statReviews").isEmpty());
        }

        ArgumentCaptor<ListingRequest> boundRequest = ArgumentCaptor.forClass(ListingRequest.class);
        verify(listingService).listPlayer(boundRequest.capture(), eq(playerStatsProvider), eq(listingDataProvider));
        assertEquals(List.of(), boundRequest.getValue().statDecisions());
        verify(listingService).previewListing(boundRequest.capture(), eq(playerStatsProvider), eq(listingDataProvider));
        assertEquals(List.of(), boundRequest.getValue().statDecisions());
        ArgumentCaptor<ManualListingRequest> manualRequest = ArgumentCaptor.forClass(ManualListingRequest.class);
        verify(manualListingService).listPlayer(manualRequest.capture(), any(MultipartFile.class));
        assertEquals(List.of(), manualRequest.getValue().listingRequest().statDecisions());
    }

    @ParameterizedTest
    @EnumSource(ListingStatAction.class)
    void allListingEndpointsBindDecisionsAndPreserveRawRatingInReviews(ListingStatAction action) throws Exception {
        // 요청의 선택과 응답의 원본·계산용 평점을 각각 확인한다.
        boolean neutral = action == ListingStatAction.USE_NEUTRAL_RATING;
        var resolution = neutral ? ListingStatReviewResolution.ADMIN_NEUTRAL
                : ListingStatReviewResolution.ADMIN_EXCLUDED;
        var review = new AdminPlayerResponse.StatReview(2024, 50L, 39L, "Team", "League",
                1, 0, 0, null, ListingStatReviewReason.MISSING_RATING, resolution, neutral ? 6500 : null);
        stubListingResponses(listingService, manualListingService, List.of(review));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String request = listingJson("""
                ,"statDecisions":[{"seasonYear":2024,"teamId":50,"leagueId":39,"action":"%s"}]
                """.formatted(action));
        for (String endpoint : List.of("", "/preview", "/manual")) {
            mvc.perform(listingHttpRequest(endpoint, request))
                    .andExpect(status().is(endpoint.equals("/preview") ? 200 : 201))
                    .andExpect(jsonPath("$.statReviews[0].seasonYear").value(2024))
                    .andExpect(jsonPath("$.statReviews[0].teamId").value(50))
                    .andExpect(jsonPath("$.statReviews[0].leagueId").value(39))
                    .andExpect(jsonPath("$.statReviews[0].minutes").value(0))
                    .andExpect(jsonPath("$.statReviews[0].avgRatingMilli").hasJsonPath())
                    .andExpect(jsonPath("$.statReviews[0].avgRatingMilli").value(nullValue()))
                    .andExpect(jsonPath("$.statReviews[0].reason").value("MISSING_RATING"))
                    .andExpect(jsonPath("$.statReviews[0].resolution").value(resolution.name()))
                    .andExpect(jsonPath("$.statReviews[0].effectiveRatingMilli").hasJsonPath())
                    .andExpect(jsonPath("$.statReviews[0].effectiveRatingMilli")
                            .value(neutral ? org.hamcrest.Matchers.is(6500) : nullValue()));
        }

        List<ListingRequest.StatDecision> expected = List.of(new ListingRequest.StatDecision(2024, 50L, 39L, action));
        ArgumentCaptor<ListingRequest> boundRequest = ArgumentCaptor.forClass(ListingRequest.class);
        verify(listingService).listPlayer(boundRequest.capture(), eq(playerStatsProvider), eq(listingDataProvider));
        assertEquals(expected, boundRequest.getValue().statDecisions());
        verify(listingService).previewListing(boundRequest.capture(), eq(playerStatsProvider), eq(listingDataProvider));
        assertEquals(expected, boundRequest.getValue().statDecisions());
        ArgumentCaptor<ManualListingRequest> manualRequest = ArgumentCaptor.forClass(ManualListingRequest.class);
        verify(manualListingService).listPlayer(manualRequest.capture(), any(MultipartFile.class));
        assertEquals(expected, manualRequest.getValue().listingRequest().statDecisions());
    }

    @Test
    void allListingEndpointsRejectUnknownStatDecisionAction() throws Exception {
        // 허용되지 않은 enum 문자열이 서비스 실행 전에 JSON 바인딩에서 거절되는지 확인한다.
        String request = listingJson("""
                ,"statDecisions":[{"seasonYear":2024,"teamId":50,"leagueId":39,"action":"UNKNOWN"}]
                """);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        for (String endpoint : List.of("", "/preview", "/manual")) {
            mvc.perform(listingHttpRequest(endpoint, request)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(listingService, manualListingService);
    }

    @ParameterizedTest
    @EnumSource(value = ErrorCode.class, names = {"LISTING_REVIEW_REQUIRED", "INVALID_LISTING_STAT_DECISION",
            "LISTING_DATA_INSUFFICIENT"})
    void listingErrorsExposeStableProblemDetailStatusAndCode(ErrorCode code) throws Exception {
        // 전역 예외 처리기를 포함해 HTTP 상태와 기계 판독용 code를 확인한다.
        when(listingService.listPlayer(any(ListingRequest.class), eq(playerStatsProvider), eq(listingDataProvider)))
                .thenThrow(new BusinessException(code));
        when(listingService.previewListing(any(ListingRequest.class), eq(playerStatsProvider), eq(listingDataProvider)))
                .thenThrow(new BusinessException(code));
        when(manualListingService.listPlayer(any(ManualListingRequest.class), any(MultipartFile.class)))
                .thenThrow(new BusinessException(code));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
        int expectedStatus = code == ErrorCode.INVALID_LISTING_STAT_DECISION ? 400 : 422;
        for (String endpoint : List.of("", "/preview", "/manual")) {
            mvc.perform(listingHttpRequest(endpoint, listingJson("")))
                    .andExpect(status().is(expectedStatus))
                    .andExpect(jsonPath("$.status").value(expectedStatus))
                    .andExpect(jsonPath("$.code").value(code.name()))
                    .andExpect(jsonPath("$.detail").value(code.getMessage()));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "USER", "ADMIN"})
    void actualSecurityChainProtectsAllListingEndpoints(String role) throws Exception {
        // 기존 SecurityConfig와 JwtAuthFilter를 통해 인증·역할 검사를 실제 수행한다.
        try (AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(ListingSecurityTestConfig.class);
            context.refresh();
            ListingService securedListingService = context.getBean(ListingService.class);
            ManualListingService securedManualService = context.getBean(ManualListingService.class);
            if (!role.isEmpty()) {
                JwtTokenProvider tokens = context.getBean(JwtTokenProvider.class);
                when(tokens.validateAccessToken("test-token")).thenReturn(true);
                when(tokens.getMemberId("test-token")).thenReturn(1L);
                when(tokens.getRole("test-token")).thenReturn(role);
                when(context.getBean(MemberRepository.class).findById(1L)).thenReturn(Optional.of(
                        new Member("test@example.com", "hash", "Tester", Role.valueOf(role), Instant.EPOCH)));
            }
            if (role.equals("ADMIN")) {
                stubListingResponses(securedListingService, securedManualService, List.of());
            }
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
            for (String endpoint : List.of("", "/preview", "/manual")) {
                AbstractMockHttpServletRequestBuilder<?> request = listingHttpRequest(endpoint, listingJson(""));
                if (!role.isEmpty()) {
                    request.header("Authorization", "Bearer test-token");
                }
                int expectedStatus = role.isEmpty() ? 401 : role.equals("USER") ? 403
                        : endpoint.equals("/preview") ? 200 : 201;
                var response = mvc.perform(request).andExpect(status().is(expectedStatus));
                if (role.equals("ADMIN")) {
                    response.andExpect(jsonPath("$.statReviews").isEmpty());
                }
            }
            if (!role.equals("ADMIN")) {
                verifyNoInteractions(securedListingService, securedManualService);
            }
        }
    }

    private static String listingJson(String decisionsJson) {
        return """
                {"externalPlayerId":276,"name":"Player","photoUrl":"photo",
                 "team":"Team","position":"FW","marketValueEurK":505%s}
                """.formatted(decisionsJson);
    }

    private static AbstractMockHttpServletRequestBuilder<?> listingHttpRequest(String endpoint, String listingRequest) {
        if (!endpoint.equals("/manual")) {
            return post("/api/admin/players/list-player" + endpoint)
                    .contentType(MediaType.APPLICATION_JSON).content(listingRequest);
        }
        String manualRequest = """
                {"listingRequest":%s,"seasonStats":[{"seasonYear":2024,"stats":[
                 {"teamId":50,"leagueId":39,"appearances":1,"lineups":0,"goals":0,"assists":0,
                  "avgRatingMilli":null,"redCards":0,"minutes":0}]}],
                 "teams":[{"apiFootballTeamId":50,"name":"Team","national":false}],"transfers":[],
                 "seasonCalendars":[{"seasonYear":2024,"competitions":[
                  {"leagueId":39,"startDate":"2024-08-01","endDate":"2025-05-31"}]}]}
                """.formatted(listingRequest);
        return multipart("/api/admin/players/list-player/manual")
                .file(new MockMultipartFile("request", "", "application/json", manualRequest.getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("teamSeasonFixturesCsv", "fixtures.csv", "text/csv", "fixture".getBytes(StandardCharsets.UTF_8)));
    }

    private static void stubListingResponses(ListingService listingService, ManualListingService manualListingService,
                                             List<AdminPlayerResponse.StatReview> reviews) {
        when(listingService.listPlayer(any(ListingRequest.class), any(), any()))
                .thenReturn(new AdminPlayerResponse.ListingResult(42L, List.of(), reviews));
        when(manualListingService.listPlayer(any(ManualListingRequest.class), any(MultipartFile.class)))
                .thenReturn(new AdminPlayerResponse.ListingResult(42L, List.of(), reviews));
        when(listingService.previewListing(any(ListingRequest.class), any(), any()))
                .thenReturn(new AdminPlayerResponse.ListingPreview(10_000L, 4_000L, 20_000L, 10_000L,
                        true, List.of(), List.of(), "API_FOOTBALL", "OPTA", LocalDate.of(2026, 9, 1), List.of(), reviews));
    }

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, GlobalExceptionHandler.class})
    static class ListingSecurityTestConfig {
        @Bean
        ListingService listingService() {
            return mock(ListingService.class);
        }

        @Bean
        ManualListingService manualListingService() {
            return mock(ManualListingService.class);
        }

        @Bean
        JwtTokenProvider jwtTokenProvider() {
            return mock(JwtTokenProvider.class);
        }

        @Bean
        MemberRepository memberRepository() {
            return mock(MemberRepository.class);
        }

        @Bean
        JwtAuthFilter jwtAuthFilter(JwtTokenProvider tokens, MemberRepository members) {
            return new JwtAuthFilter(tokens, members);
        }

        @Bean
        AdminPlayerController adminPlayerController(ListingService listingService, ManualListingService manualListingService) {
            return new AdminPlayerController(listingService, manualListingService,
                    mock(ApiFootballPlayerStatsProvider.class), mock(ApiFootballListingDataProvider.class),
                    mock(CompetitionRepository.class), mock(LeagueCatalogImporter.class), mock(CupCatalogImporter.class),
                    mock(PlayerService.class), mock(MarketQueryService.class), mock(AccountTransactionService.class));
        }
    }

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
