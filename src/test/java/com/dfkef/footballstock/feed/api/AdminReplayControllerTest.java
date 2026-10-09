package com.dfkef.footballstock.feed.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.dfkef.footballstock.feed.dto.AdminReplayResponse;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileNormalizer;
import com.dfkef.footballstock.feed.provider.ReplayProvider;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import com.dfkef.footballstock.feed.service.ReplayBasedSyncService;
import com.dfkef.footballstock.feed.service.ReplayFixtureFileService;
import com.dfkef.footballstock.global.auth.JwtAuthFilter;
import com.dfkef.footballstock.global.auth.JwtTokenProvider;
import com.dfkef.footballstock.global.config.SecurityConfig;
import com.dfkef.footballstock.global.error.GlobalExceptionHandler;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.repository.MemberRepository;
import jakarta.servlet.Filter;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.ObjectMapper;

/** HTTP 바인딩·JSON·검증은 standalone으로, ADMIN 정책은 실제 Security 필터 체인으로 검증한다. */
class AdminReplayControllerTest {

    private static final Instant STARTED_AT = Instant.parse("2026-09-23T12:00:00Z");
    private final ReplayProvider replayProvider = mock(ReplayProvider.class);
    private final ReplayBasedSyncService replayBasedSyncService = mock(ReplayBasedSyncService.class);
    private final ReplayFixtureFileService replayFixtureFileService = mock(ReplayFixtureFileService.class);
    private final AdminReplayController controller = new AdminReplayController(
            replayProvider, replayBasedSyncService, replayFixtureFileService);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void listsReplayFileFieldsAsJson() throws Exception {
        when(replayFixtureFileService.getFiles()).thenReturn(List.of(
                new AdminReplayResponse.File("1353180.json", "1353180", "Premier League",
                        "Home", "Away", 4, true, STARTED_AT)));

        mvc.perform(get("/api/admin/replay/files"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].fileName").value("1353180.json"))
                .andExpect(jsonPath("$[0].externalFixtureId").value("1353180"))
                .andExpect(jsonPath("$[0].competition").value("Premier League"))
                .andExpect(jsonPath("$[0].homeTeam").value("Home"))
                .andExpect(jsonPath("$[0].awayTeam").value("Away"))
                .andExpect(jsonPath("$[0].eventCount").value(4))
                .andExpect(jsonPath("$[0].hasOdds").value(true))
                .andExpect(jsonPath("$[0].uploadedAt").exists());
        verify(replayFixtureFileService).getFiles();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void returnsReplayStatusFieldsForRunningAndStoppedSession(boolean running) throws Exception {
        when(replayProvider.getStatus(10L)).thenReturn(new AdminReplayResponse.Status(
                10L, running, running ? 6 : null, running ? STARTED_AT : null,
                running ? 42L : 0L, running ? 3 : 0, running ? 4 : 0));

        var result = mvc.perform(get("/api/admin/replay/10/status"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.fixtureId").value(10))
                .andExpect(jsonPath("$.running").value(running))
                .andExpect(jsonPath("$.elapsedMatchMinute").value(running ? 42 : 0))
                .andExpect(jsonPath("$.processedEventCount").value(running ? 3 : 0))
                .andExpect(jsonPath("$.totalEventCount").value(running ? 4 : 0));
        if (running) {
            result.andExpect(jsonPath("$.speed").value(6)).andExpect(jsonPath("$.startedAt").exists());
        } else {
            result.andExpect(jsonPath("$.speed").doesNotExist()).andExpect(jsonPath("$.startedAt").doesNotExist());
        }
        verify(replayProvider).getStatus(10L);
    }

    @Test
    void uploadsMultipartFileAndConvertsDecimalOddsToMilli() throws Exception {
        byte[] fixtureBytes = "{\"externalFixtureId\":\"1353180\"}".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1353180.json", "application/json", fixtureBytes);
        MockMultipartFile odds = new MockMultipartFile("odds", "", "application/json",
                "{\"homeWinOdds\":2.30,\"drawOdds\":3.60,\"awayWinOdds\":2.62}".getBytes(StandardCharsets.UTF_8));
        when(replayFixtureFileService.upload(any(MultipartFile.class), eq(new OddsQuote(2300, 3600, 2620))))
                .thenReturn("1353180.json");

        mvc.perform(multipart("/api/admin/replay/files").file(fixtureFile).file(odds))
                .andExpect(status().isOk()).andExpect(content().string("1353180.json"));
        ArgumentCaptor<MultipartFile> uploaded = ArgumentCaptor.forClass(MultipartFile.class);
        verify(replayFixtureFileService).upload(uploaded.capture(), eq(new OddsQuote(2300, 3600, 2620)));
        assertEquals("1353180.json", uploaded.getValue().getOriginalFilename());
        assertEquals("application/json", uploaded.getValue().getContentType());
        assertArrayEquals(fixtureBytes, uploaded.getValue().getBytes());
    }

    @Test
    void uploadsFileWithoutOptionalManualOdds() throws Exception {
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1353180.json", "application/json", "{}".getBytes(StandardCharsets.UTF_8));
        when(replayFixtureFileService.upload(any(MultipartFile.class), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn("1353180.json");

        mvc.perform(multipart("/api/admin/replay/files").file(fixtureFile))
                .andExpect(status().isOk()).andExpect(content().string("1353180.json"));
        verify(replayFixtureFileService).upload(any(MultipartFile.class), org.mockito.ArgumentMatchers.isNull());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"homeWinOdds\":1.000,\"drawOdds\":3.60,\"awayWinOdds\":2.62}",
            "{\"homeWinOdds\":2.30,\"drawOdds\":3.6001,\"awayWinOdds\":2.62}",
            "{\"homeWinOdds\":2.30,\"drawOdds\":3.60}"
    })
    void rejectsInvalidOddsPartBeforeUpload(String oddsJson) throws Exception {
        mvc.perform(multipart("/api/admin/replay/files")
                        .file(new MockMultipartFile("fixtureFile", "1353180.json", "application/json", "{}".getBytes(StandardCharsets.UTF_8)))
                        .file(new MockMultipartFile("odds", "", "application/json", oddsJson.getBytes(StandardCharsets.UTF_8))))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(replayFixtureFileService);
    }

    @Test
    void rejectsMissingMultipartFileBeforeUpload() throws Exception {
        mvc.perform(multipart("/api/admin/replay/files")).andExpect(status().isBadRequest());
        verifyNoInteractions(replayFixtureFileService);
    }

    @Test
    void returnsProblemDetailForEmptyFileRejectedByRealUploadService() throws Exception {
        ReplayFixtureFileRepository repository = mock(ReplayFixtureFileRepository.class);
        ObjectMapper mapper = new ObjectMapper();
        ReplayFixtureFileService service = new ReplayFixtureFileService(repository, mapper,
                Clock.fixed(STARTED_AT, ZoneOffset.UTC), new ReplayFixtureFileNormalizer(mapper));
        MockMvc connectedMvc = MockMvcBuilders.standaloneSetup(
                        new AdminReplayController(replayProvider, replayBasedSyncService, service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();

        // 서비스의 실제 파일 검증에서 발생한 오류가 운영 advice를 통해 HTTP 오류로 변환된다.
        connectedMvc.perform(multipart("/api/admin/replay/files")
                        .file(new MockMultipartFile("fixtureFile", "empty.json", "application/json", new byte[0])))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("INVALID_REPLAY_FIXTURE_FILE"))
                .andExpect(jsonPath("$.detail").value("Replay fixture file must contain a supported JSON fixture object"));
        verifyNoInteractions(repository, replayProvider, replayBasedSyncService);
    }

    @Test
    void preparesUploadedFileFromRequiredQueryParameter() throws Exception {
        when(replayBasedSyncService.prepareFromFixtureFile("1353180.json")).thenReturn(10L);
        mvc.perform(post("/api/admin/replay/prepare").param("fixtureFileName", "1353180.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string("10"));
        verify(replayBasedSyncService).prepareFromFixtureFile("1353180.json");
    }

    @Test
    void rejectsMissingPrepareParameterBeforeRegistration() throws Exception {
        mvc.perform(post("/api/admin/replay/prepare")).andExpect(status().isBadRequest());
        verifyNoInteractions(replayBasedSyncService);
    }

    @ParameterizedTest
    @CsvSource({"DEFAULT,30", "6,6"})
    void startsReplayWithDefaultOrExplicitSpeed(String speed, int expectedSpeed) throws Exception {
        var request = post("/api/admin/replay/10/start");
        if (!speed.equals("DEFAULT")) {
            request.param("speed", speed);
        }
        mvc.perform(request).andExpect(status().isOk()).andExpect(content().string(""));
        verify(replayProvider).start(10L, expectedSpeed);
    }

    @Test
    void stopsReplayThroughPostAndReturnsEmptyBody() throws Exception {
        mvc.perform(post("/api/admin/replay/10/stop"))
                .andExpect(status().isOk()).andExpect(content().string(""));
        verify(replayProvider).stop(10L);
    }

    @ParameterizedTest
    @CsvSource({"ANONYMOUS,401", "USER,403", "BOT,403", "ADMIN,200"})
    void adminEndpointRequiresCurrentAdminRoleThroughRealSecurityChain(String role, int expectedStatus) throws Exception {
        SecurityContextHolder.clearContext();
        try (AnnotationConfigWebApplicationContext context = new AnnotationConfigWebApplicationContext()) {
            context.setServletContext(new MockServletContext());
            context.register(AdminSecurityConfig.class);
            context.refresh();
            ReplayFixtureFileService files = context.getBean(ReplayFixtureFileService.class);
            when(files.getFiles()).thenReturn(List.of());
            var request = get("/api/admin/replay/files");
            if (!role.equals("ANONYMOUS")) {
                JwtTokenProvider tokens = context.getBean(JwtTokenProvider.class);
                MemberRepository members = context.getBean(MemberRepository.class);
                when(tokens.validateAccessToken("current-token")).thenReturn(true);
                when(tokens.getMemberId("current-token")).thenReturn(1L);
                when(tokens.getRole("current-token")).thenReturn(role);
                when(members.findById(1L)).thenReturn(Optional.of(
                        new Member("current@test.local", "hash", "current", Role.valueOf(role), STARTED_AT)));
                request.header("Authorization", "Bearer current-token");
            }
            MockMvc securedMvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
            var response = securedMvc.perform(request).andExpect(status().is(expectedStatus));
            if (expectedStatus == 200) {
                response.andExpect(content().json("[]"));
                verify(files).getFiles();
            } else {
                verifyNoInteractions(files);
            }
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Configuration
    @EnableWebMvc
    @Import({SecurityConfig.class, AdminReplayController.class})
    static class AdminSecurityConfig {
        @Bean ReplayProvider replayProvider() { return mock(ReplayProvider.class); }
        @Bean ReplayBasedSyncService syncService() { return mock(ReplayBasedSyncService.class); }
        @Bean ReplayFixtureFileService fileService() { return mock(ReplayFixtureFileService.class); }
        @Bean JwtTokenProvider tokenProvider() { return mock(JwtTokenProvider.class); }
        @Bean MemberRepository memberRepository() { return mock(MemberRepository.class); }
        @Bean JwtAuthFilter jwtAuthFilter(JwtTokenProvider tokens, MemberRepository members) {
            return new JwtAuthFilter(tokens, members);
        }
    }
}
