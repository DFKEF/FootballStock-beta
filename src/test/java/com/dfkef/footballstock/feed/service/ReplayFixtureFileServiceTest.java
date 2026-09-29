package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.ReplayFixtureFile;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileNormalizer;
import com.dfkef.footballstock.feed.provider.ReplayFixtureFileReader;
import com.dfkef.footballstock.feed.provider.ReplayFixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.ReplayFixtureFileRepository;
import com.dfkef.footballstock.global.error.BusinessException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.ObjectMapper;

class ReplayFixtureFileServiceTest {

    private final ReplayFixtureFileRepository repository = mock(ReplayFixtureFileRepository.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ReplayFixtureFileService service = new ReplayFixtureFileService(
            repository,
            objectMapper,
            Clock.fixed(Instant.parse("2026-09-23T12:00:00Z"), ZoneOffset.UTC),
            new ReplayFixtureFileNormalizer(objectMapper)
    );

    @Test
    void listsUploadedReplayFixtureFiles() {
        Instant uploadedAt = Instant.parse("2026-09-22T12:00:00Z");
        when(repository.findAllByOrderByUploadedAtDescIdDesc()).thenReturn(List.of(
                ReplayFixtureFile.builder()
                        .fileName("1208039.json")
                        .content("""
                                {
                                  "externalFixtureId": "1208039",
                                  "competition": "Premier League",
                                  "homeTeam": "Manchester City",
                                  "awayTeam": "Burnley",
                                  "odds": {"homeWinOddsMilli": 1500},
                                  "events": [{}, {}]
                                }
                                """)
                        .uploadedAt(uploadedAt)
                        .build()
        ));

        var file = service.getFiles().getFirst();

        assertEquals("1208039.json", file.fileName());
        assertEquals("Manchester City", file.homeTeam());
        assertEquals(2, file.eventCount());
        assertTrue(file.hasOdds());
        assertEquals(uploadedAt, file.uploadedAt());
    }

    @Test
    void uploadsApiFootballFixtureResponseWithManualOdds() {
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile",
                "1353180.json",
                "application/json",
                """
                {
                  "get": "fixtures",
                  "response": [{
                    "fixture": {
                      "id": 1353180,
                      "date": "2025-03-05T20:00:00+00:00",
                      "status": {"elapsed": 90}
                    },
                    "league": {"id": 2, "name": "UEFA Champions League"},
                    "teams": {
                      "home": {"id": 157, "name": "Bayern Munchen"},
                      "away": {"id": 168, "name": "Bayer Leverkusen"}
                    },
                    "events": [{
                      "time": {"elapsed": 9, "extra": null},
                      "team": {"id": 157},
                      "player": {"id": 184, "name": "H. Kane"},
                      "assist": {"id": 19617, "name": "M. Olise"},
                      "type": "Goal",
                      "detail": "Normal Goal"
                    }],
                    "players": [{
                      "team": {"id": 157},
                      "players": [{
                        "player": {"id": 184},
                        "statistics": [{
                          "games": {"minutes": 90, "rating": "9.0"},
                          "goals": {"total": 2, "assists": 0},
                          "cards": {"red": 0}
                        }]
                      }]
                    }]
                  }]
                }
                """.getBytes()
        );
        when(repository.findByFileName("1353180.json")).thenReturn(java.util.Optional.empty());
        when(repository.save(any(ReplayFixtureFile.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        String fileName = service.upload(
                fixtureFile,
                new OddsQuote(2_300, 3_600, 2_620)
        );

        ArgumentCaptor<ReplayFixtureFile> storedFile = ArgumentCaptor.forClass(ReplayFixtureFile.class);
        verify(repository).save(storedFile.capture());
        var storedJson = objectMapper.readTree(storedFile.getValue().getContent());
        assertEquals("1353180.json", fileName);
        assertEquals("1353180", storedJson.path("externalFixtureId").asString());
        assertEquals("UEFA Champions League", storedJson.path("competition").asString());
        assertEquals(2, storedJson.path("externalCompetitionId").asLong());
        assertEquals(157, storedJson.path("homeExternalTeamId").asLong());
        assertEquals(168, storedJson.path("awayExternalTeamId").asLong());
        assertEquals("Bayern Munchen", storedJson.path("homeTeam").asString());
        assertEquals("Bayer Leverkusen", storedJson.path("awayTeam").asString());
        assertEquals(2, storedJson.path("events").size());
        assertEquals(1, storedJson.path("stats").size());
        assertEquals(9_000, storedJson.path("stats").path(0).path("ratingMilli").asInt());
        assertEquals(2_300, storedJson.path("odds").path("homeWinOddsMilli").asLong());
        assertEquals(3_600, storedJson.path("odds").path("drawOddsMilli").asLong());
        assertEquals(2_620, storedJson.path("odds").path("awayWinOddsMilli").asLong());

        when(repository.findByFileName(fileName))
                .thenReturn(java.util.Optional.of(storedFile.getValue()));
        var oddsProvider = new ReplayFixtureOddsProvider(
                new ReplayFixtureFileReader(objectMapper, repository));
        assertEquals(new OddsQuote(2_300, 3_600, 2_620),
                oddsProvider.readFromFixtureFile(fileName).orElseThrow());
    }

    @Test
    void reuploadOfPreviouslyStoredFileAddsManualOdds() {
        String fixtureJson = """
                {"externalFixtureId":"1353180","competition":"Cup",
                 "homeTeam":"Home","awayTeam":"Away",
                 "kickoffAt":"2025-03-05T20:00:00Z","events":[],"stats":[]}
                """;
        ReplayFixtureFile stored = ReplayFixtureFile.builder()
                .fileName("1353180.json")
                .content(fixtureJson)
                .uploadedAt(Instant.parse("2026-09-22T12:00:00Z"))
                .build();
        when(repository.findByFileName("1353180.json"))
                .thenReturn(java.util.Optional.of(stored));
        when(repository.findWithLockByFileName("1353180.json"))
                .thenReturn(java.util.Optional.of(stored));
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1353180.json", "application/json", fixtureJson.getBytes());

        String fileName = service.upload(fixtureFile, new OddsQuote(2_300, 3_600, 2_620));

        assertEquals("1353180.json", fileName);
        assertEquals(2_300,
                objectMapper.readTree(stored.getContent()).path("odds")
                        .path("homeWinOddsMilli").asLong());
    }

    @Test
    void reuploadAddsExternalIdsToPreviouslyStoredApiFixture() throws java.io.IOException {
        String oldContent = """
                {"externalFixtureId":"1224064","competition":"Bundesliga",
                 "homeTeam":"FC St. Pauli","awayTeam":"Bayern München",
                 "kickoffAt":"2024-11-09T14:30:00+00:00","events":[],"stats":[],
                 "odds":{"homeWinOddsMilli":13000,"drawOddsMilli":7000,
                         "awayWinOddsMilli":1200}}
                """;
        ReplayFixtureFile stored = ReplayFixtureFile.builder()
                .fileName("1224064.json")
                .content(oldContent)
                .uploadedAt(Instant.parse("2026-09-23T12:40:32Z"))
                .build();
        when(repository.findByFileName("1224064.json"))
                .thenReturn(java.util.Optional.of(stored));
        when(repository.findWithLockByFileName("1224064.json"))
                .thenReturn(java.util.Optional.of(stored));
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1224064.json", "application/json",
                """
                        {"response":[{"fixture":{"id":1224064,
                         "date":"2024-11-09T14:30:00+00:00"},
                         "league":{"id":78,"name":"Bundesliga"},
                         "teams":{"home":{"id":186,"name":"FC St. Pauli"},
                                  "away":{"id":157,"name":"Bayern München"}},
                         "events":[],"players":[]}]}
                        """.getBytes());

        assertEquals("1224064.json", service.upload(
                fixtureFile, new OddsQuote(13_000, 7_000, 1_200)));
        assertEquals(78, objectMapper.readTree(stored.getContent())
                .path("externalCompetitionId").asLong());
        assertEquals(186, objectMapper.readTree(stored.getContent())
                .path("homeExternalTeamId").asLong());
        assertEquals(157, objectMapper.readTree(stored.getContent())
                .path("awayExternalTeamId").asLong());
    }

    @Test
    void keepsOddsAlreadyPresentInFixtureJson() {
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1208037.json", "application/json",
                """
                        {"externalFixtureId":"1208037","odds":{
                         "homeWinOddsMilli":1500,"drawOddsMilli":4500,"awayWinOddsMilli":7000}}
                        """.getBytes());
        when(repository.findByFileName("1208037.json"))
                .thenReturn(java.util.Optional.empty());
        when(repository.save(any(ReplayFixtureFile.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.upload(fixtureFile, new OddsQuote(2_300, 3_600, 2_620));

        ArgumentCaptor<ReplayFixtureFile> stored = ArgumentCaptor.forClass(ReplayFixtureFile.class);
        verify(repository).save(stored.capture());
        var savedOdds = objectMapper.readTree(stored.getValue().getContent()).path("odds");
        assertEquals(1_500, savedOdds.path("homeWinOddsMilli").asLong());
        assertEquals(4_500, savedOdds.path("drawOddsMilli").asLong());
        assertEquals(7_000, savedOdds.path("awayWinOddsMilli").asLong());
    }

    @Test
    void rejectsFixtureWithoutJsonOrManualOddsAtUpload() {
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1208038.json", "application/json",
                "{\"externalFixtureId\":\"1208038\"}".getBytes());

        assertThrows(BusinessException.class, () -> service.upload(fixtureFile, null));
    }

    @Test
    void rejectsApiFixtureWithoutAllExternalIds() {
        MockMultipartFile fixtureFile = new MockMultipartFile(
                "fixtureFile", "1224064.json", "application/json", """
                        {"response":[{"fixture":{"id":1224064,"date":"2024-11-09T14:30:00Z"},
                         "league":{"id":78,"name":"Bundesliga"},
                         "teams":{"home":{"name":"FC St. Pauli"},
                                  "away":{"id":157,"name":"Bayern München"}}}]}
                        """.getBytes());

        assertThrows(BusinessException.class,
                () -> service.upload(fixtureFile, new OddsQuote(13_000, 7_000, 1_200)));
    }
}
