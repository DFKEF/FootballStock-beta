package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.FixtureWeightCalculator;
import com.dfkef.footballstock.economy.dto.WeightPair;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileReader;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileNormalizer;
import com.dfkef.footballstock.feed.provider.ReplayFixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.ReplayMatchStatProvider;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.ObjectMapper;

/**
 * {@link ReplayBasedSyncService} — 리플레이 픽스처 경기 등록과 odds 스냅샷 스펙.
 * <p>
 * 핵심 검증 의도: <b>Manual과 같은 공통 검증(대상 대회 필터, D36)이 이 경로에도
 * 그대로 적용되는가.</b> 두 구현체는 {@link FixtureSyncService#validateDraft}를 공유한다.
 * <p>
 * 검증 근거 문서:
 * <ul>
 *   <li>PLAYER-EXCHANGE-DESIGN D36 — 대상 대회 필터, Replay odds는 픽스처 JSON의
 *       당시 odds(football-data.co.uk)</li>
 *   <li>DOMAIN-MODEL-MAP §2 F — REPLAY는 API-Football 번호를 그대로 쓴다
 *       (같은 경기 = 같은 번호 = 단독 UNIQUE 한 행)</li>
 *   <li>ReplayBasedSyncService javadoc — 리플레이는 과거 실경기라 "킥오프가 미래"
 *       검증 대신 재생용 가상 킥오프(주입 Clock 기준)를 쓴다</li>
 * </ul>
 */
class ReplayBasedSyncServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-07-23T12:00:00Z");

    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final ReplayMatchStatProvider replayMatchStatProvider = mock(ReplayMatchStatProvider.class);
    private final FixtureWeightCalculator fixtureWeightCalculator = mock(FixtureWeightCalculator.class);
    private final FixtureRosterService fixtureRosterService = mock(FixtureRosterService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ReplayFixtureFileRepository replayFixtureFileRepository = mock(ReplayFixtureFileRepository.class);
    private final CompetitionClassificationRepository competitionClassificationRepository =
            mock(CompetitionClassificationRepository.class);
    private final ReplayFixtureFileReader fixtureFileReader =
            new ReplayFixtureFileReader(objectMapper, replayFixtureFileRepository);
    private final Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
    private final ReplayBasedSyncService service = new ReplayBasedSyncService(
            new FixtureSaveService(fixtureRepository, fixtureWeightCalculator, clock,
                    mock(com.dfkef.footballstock.economy.service.DividendService.class)),
            new ReplayFixtureOddsProvider(fixtureFileReader),
            replayMatchStatProvider,
            fixtureRosterService,
            fixtureFileReader,
            competitionClassificationRepository,
            clock
    );

    @ParameterizedTest(name = "{1}: \"{0}\" 거부")
    @CsvSource({
            "Club Friendlies,      친선전 (D36 제외)",
            "UEFA Nations League,  국가대표 경기 (D36 제외)",
    })
    @DisplayName("대상 대회 필터는 Manual과 공유한다: 친선전·국가대표 거부 (D36)")
    void rejectsNonClubCompetitions(String competition, String label) {
        // ManualSyncServiceTest의 같은 이름 테스트와 짝 — 등록 경로가 달라도
        // "공식 클럽 경기만"(D36) 규칙은 동일하게 적용돼야 한다 (공통 검증 스펙).
        // 리플레이는 과거 경기이므로 킥오프는 과거로 둔다 — 여기서 깨는 조건은 대회 하나뿐
        FixtureDraft draft = new FixtureDraft(
                "9999902", competition, "England", "Wales",
                Instant.parse("2024-03-01T15:00:00Z"), null, null, null);

        assertThrows(BusinessException.class, () -> service.registerFixture(draft));
    }

    @Test
    @DisplayName("리플레이 파일에 odds가 있으면 경기 등록 후 w까지 스냅샷한다")
    void preparesFixtureWithOdds() {
        givenStoredFixture("fixture-with-odds.json");
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(1L);
        when(fixtureRepository.save(any(Fixture.class))).thenReturn(fixture);
        when(fixtureWeightCalculator.calculate(1_500L, 4_500L, 7_000L))
                .thenReturn(new WeightPair(500L, 1_400L));

        assertEquals(1L, service.prepareFromFixtureFile("fixture-with-odds.json"));
        org.mockito.ArgumentCaptor<Fixture> saved = org.mockito.ArgumentCaptor.forClass(Fixture.class);
        verify(fixtureRepository).save(saved.capture());
        assertEquals("REPLAY", saved.getValue().getProvider());

        verify(fixture).snapshotOdds(
                1_500L, 4_500L, 7_000L,
                500L, 1_400L,
                "REPLAY", FIXED_NOW
        );
    }

    @Test
    void preparesClassifiedBundesligaFixtureByLeagueId() {
        String fileName = "1224064.json";
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", fileName, "application/json", """
                        {"response":[{"fixture":{"id":1224064,
                         "date":"2024-11-09T14:30:00+00:00"},
                         "league":{"id":78,"name":"Bundesliga"},
                         "teams":{"home":{"id":186,"name":"FC St. Pauli"},
                                  "away":{"id":157,"name":"Bayern München"}},
                         "events":[],"players":[]}]}
                        """.getBytes());
        AtomicReference<ReplayFixtureFile> stored = new AtomicReference<>();
        when(replayFixtureFileRepository.findByFileName(fileName))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(replayFixtureFileRepository.save(any(ReplayFixtureFile.class)))
                .thenAnswer(invocation -> {
                    ReplayFixtureFile saved = invocation.getArgument(0);
                    stored.set(saved);
                    return saved;
                });
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(1L);
        when(fixtureRepository.save(any(Fixture.class))).thenReturn(fixture);
        when(fixtureWeightCalculator.calculate(13_000L, 7_000L, 1_200L))
                .thenReturn(new WeightPair(1_500L, 500L));
        when(competitionClassificationRepository.findById(78L))
                .thenReturn(Optional.of(CompetitionClassification.builder()
                        .apiFootballLeagueId(78L)
                        .competitionType(CompetitionType.DOMESTIC_LEAGUE)
                        .build()));

        ReplayFixtureFileService uploadService = new ReplayFixtureFileService(
                replayFixtureFileRepository, objectMapper, clock,
                new ReplayFixtureFileNormalizer(objectMapper));
        assertEquals(fileName, uploadService.upload(
                fixtureFile, new OddsQuote(13_000L, 7_000L, 1_200L)));
        assertEquals(1L, service.prepareFromFixtureFile(fileName));
        ArgumentCaptor<Fixture> savedFixture = ArgumentCaptor.forClass(Fixture.class);
        verify(fixtureRepository).save(savedFixture.capture());
        assertEquals(78L, savedFixture.getValue().getExternalCompetitionId());
        assertEquals(186L, savedFixture.getValue().getHomeExternalTeamId());
        assertEquals(157L, savedFixture.getValue().getAwayExternalTeamId());
        verify(fixture).snapshotOdds(13_000L, 7_000L, 1_200L,
                1_500L, 500L, "REPLAY", FIXED_NOW);
    }

    @Test
    void uploadedFixtureWithoutOddsUsesManualOddsWhenPrepared() throws IOException {
        byte[] fixtureJson;
        try (InputStream inputStream = new ClassPathResource("replay/fixture-without-odds.json")
                .getInputStream()) {
            fixtureJson = inputStream.readAllBytes();
        }
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "fixture-without-odds.json", "application/json", fixtureJson);
        AtomicReference<ReplayFixtureFile> stored = new AtomicReference<>();
        when(replayFixtureFileRepository.findByFileName("1208038.json"))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get()));
        when(replayFixtureFileRepository.save(any(ReplayFixtureFile.class)))
                .thenAnswer(invocation -> {
                    ReplayFixtureFile saved = invocation.getArgument(0);
                    stored.set(saved);
                    return saved;
                });
        ReplayFixtureFileService uploadService = new ReplayFixtureFileService(
                replayFixtureFileRepository, objectMapper, clock,
                new ReplayFixtureFileNormalizer(objectMapper));
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(1L);
        when(fixtureRepository.save(any(Fixture.class))).thenReturn(fixture);
        when(fixtureWeightCalculator.calculate(1_500L, 4_500L, 7_000L))
                .thenReturn(new WeightPair(500L, 1_400L));

        String fileName = uploadService.upload(fixtureFile, new OddsQuote(1_500L, 4_500L, 7_000L));
        long fixtureId = service.prepareFromFixtureFile(fileName);

        assertEquals("1208038.json", fileName);
        assertEquals(1L, fixtureId);
        verify(fixture).snapshotOdds(
                1_500L, 4_500L, 7_000L, 500L, 1_400L, "REPLAY", FIXED_NOW);
    }

    @Test
    @DisplayName("리플레이 파일에 odds가 없으면 경기 등록을 거부한다")
    void rejectsFixtureWithoutOdds() {
        givenStoredFixture("fixture-without-odds.json");
        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> service.prepareFromFixtureFile("fixture-without-odds.json"));

        assertEquals(
                "Replay fixture has no odds block: fixture-without-odds.json",
                exception.getMessage());
        verify(fixtureRepository, never()).save(any(Fixture.class));
        verify(fixtureWeightCalculator, never()).calculate(anyLong(), anyLong(), anyLong());
    }

    /** 테스트 리소스의 리플레이 JSON을 업로드로 보관된 파일처럼 돌려주게 한다. */
    private void givenStoredFixture(String fixtureFileName) {
        try (InputStream inputStream = new ClassPathResource("replay/" + fixtureFileName).getInputStream()) {
            ReplayFixtureFile storedFile = ReplayFixtureFile.builder()
                    .fileName(fixtureFileName)
                    .content(new String(inputStream.readAllBytes(), StandardCharsets.UTF_8))
                    .uploadedAt(FIXED_NOW)
                    .build();
            when(replayFixtureFileRepository.findByFileName(fixtureFileName))
                    .thenReturn(Optional.of(storedFile));
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
