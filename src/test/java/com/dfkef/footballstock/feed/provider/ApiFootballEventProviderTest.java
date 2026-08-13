package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

@ExtendWith(OutputCaptureExtension.class)
class ApiFootballEventProviderTest {

    private static final long FIXTURE_ID = 10L;

    private MockRestServiceServer server;
    private Fixture fixture;
    private FixtureRepository fixtureRepository;
    private PlayerMatchEventRepository eventRepository;
    private EventIngestService eventIngestService;
    private ApiFootballEventProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder restClientBuilder = RestClient.builder();
        server = MockRestServiceServer.bindTo(restClientBuilder).build();
        fixture = mock(Fixture.class);
        fixtureRepository = mock(FixtureRepository.class);
        eventRepository = mock(PlayerMatchEventRepository.class);
        eventIngestService = mock(EventIngestService.class);
        provider = new ApiFootballEventProvider(
                restClientBuilder.build(), fixtureRepository, eventRepository, eventIngestService);

        when(fixture.getId()).thenReturn(FIXTURE_ID);
        when(fixture.getExternalFixtureId()).thenReturn("1208037");
        when(fixtureRepository.findById(FIXTURE_ID)).thenReturn(Optional.of(fixture));
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(FIXTURE_ID, "API_FOOTBALL"))
                .thenReturn(List.of());
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    @DisplayName("응답의 team.id를 정규화 이벤트의 외부 팀 ID로 보존한다")
    void mapsExternalTeamId() {
        expectResponse("""
                {
                  "errors": [],
                  "response": [
                    {
                      "time": {"elapsed": 12, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 276, "name": "E. Haaland"},
                      "assist": {"id": null, "name": null},
                      "type": "Goal",
                      "detail": "Normal Goal",
                      "comments": null
                    }
                  ]
                }
                """);

        provider.pollFixture(FIXTURE_ID);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(50L, captor.getValue().externalTeamId());
    }

    @Test
    @DisplayName("Own Goal과 Missed Penalty만 경고 후 건너뛰고 나머지 이벤트는 수집한다")
    void skipsUnsupportedGoalDetailsWithoutLosingOtherEvents(CapturedOutput output) {
        expectResponse("""
                {
                  "errors": [],
                  "response": [
                    {
                      "time": {"elapsed": 3, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 101, "name": "Own Goal Player"},
                      "assist": {"id": null, "name": null},
                      "type": "Goal",
                      "detail": "Own Goal",
                      "comments": null
                    },
                    {
                      "time": {"elapsed": 7, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 102, "name": "Penalty Player"},
                      "assist": {"id": null, "name": null},
                      "type": "Goal",
                      "detail": "Missed Penalty",
                      "comments": null
                    },
                    {
                      "time": {"elapsed": 12, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 276, "name": "E. Haaland"},
                      "assist": {"id": null, "name": null},
                      "type": "Goal",
                      "detail": "Normal Goal",
                      "comments": null
                    }
                  ]
                }
                """);

        provider.pollFixture(FIXTURE_ID);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(276L, captor.getValue().externalPlayerId());
        assertTrue(output.getAll().contains("Own Goal"));
        assertTrue(output.getAll().contains("Missed Penalty"));
    }

    @Test
    @DisplayName("골 취소 diff는 득점과 도움을 각각 취소하는 두 이벤트를 만든다")
    void createsGoalAndAssistCancellationEvents() {
        String goalEventId = "10|67||50|276|Goal|Normal Goal|277|GOAL";
        String assistEventId = "10|67||50|276|Goal|Normal Goal|277|ASSIST";
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(FIXTURE_ID, "API_FOOTBALL"))
                .thenReturn(List.of(
                        previousEvent(goalEventId, 276L, EventType.GOAL, 67),
                        previousEvent(assistEventId, 277L, EventType.ASSIST, 67)));
        expectResponse("""
                {
                  "errors": [],
                  "response": [
                    {
                      "time": {"elapsed": 70, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 276, "name": "E. Haaland"},
                      "assist": {"id": null, "name": null},
                      "type": "Var",
                      "detail": "Goal cancelled",
                      "comments": null
                    }
                  ]
                }
                """);

        provider.pollFixture(FIXTURE_ID);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService, times(2)).ingest(captor.capture());
        List<NormalizedEvent> cancellationList = captor.getAllValues();
        NormalizedEvent goalCancel = cancellationList.stream()
                .filter(event -> goalEventId.equals(event.supersedesExternalEventId()))
                .findFirst().orElseThrow();
        NormalizedEvent assistCancel = cancellationList.stream()
                .filter(event -> assistEventId.equals(event.supersedesExternalEventId()))
                .findFirst().orElseThrow();
        assertEquals(EventType.VAR_CANCEL, goalCancel.eventType());
        assertEquals(EventType.VAR_CANCEL, assistCancel.eventType());
        assertEquals(276L, goalCancel.externalPlayerId());
        assertEquals(277L, assistCancel.externalPlayerId());
        assertTrue(assistCancel.externalEventId().endsWith("|ASSIST"));
    }

    @Test
    @Disabled("API-Football 일반 VAR 원문 보존 구현 후 활성화")
    @DisplayName("일반 VAR 원문은 내부 VAR 이벤트로 보존한다")
    void preservesRawVarEvent() {
        expectResponse("""
                {
                  "errors": [],
                  "response": [
                    {
                      "time": {"elapsed": 55, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 276, "name": "E. Haaland"},
                      "assist": {"id": null, "name": null},
                      "type": "Var",
                      "detail": "Penalty confirmed",
                      "comments": null
                    }
                  ]
                }
                """);

        provider.pollFixture(FIXTURE_ID);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(EventType.VAR, captor.getValue().eventType());
    }

    @Test
    @DisplayName("레드 취소와 1분 안의 새 옐로가 유일하면 옐로가 레드를 정정한다")
    void treatsUniqueNearbyYellowAsCardCorrection() {
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(FIXTURE_ID, "API_FOOTBALL"))
                .thenReturn(List.of(previousEvent("red-old", 276L, EventType.RED_CARD, 60)));
        expectResponse(redCancellationResponse(true));

        provider.pollFixture(FIXTURE_ID);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(EventType.YELLOW_CARD, captor.getValue().eventType());
        assertEquals("red-old", captor.getValue().supersedesExternalEventId());
    }

    @Test
    @DisplayName("레드 취소에 대응하는 새 옐로가 없으면 VAR_CANCEL이 레드를 정정한다")
    void createsVarCancellationWhenCardCorrectionIsAbsent() {
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(FIXTURE_ID, "API_FOOTBALL"))
                .thenReturn(List.of(previousEvent("red-old", 276L, EventType.RED_CARD, 60)));
        expectResponse(redCancellationResponse(false));

        provider.pollFixture(FIXTURE_ID);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(EventType.VAR_CANCEL, captor.getValue().eventType());
        assertEquals("red-old", captor.getValue().supersedesExternalEventId());
    }

    @Test
    @DisplayName("레드 취소에 대응하는 옐로 후보가 둘이면 임의의 카드를 정정하지 않는다")
    void doesNotChooseAmbiguousCardCorrection() {
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(FIXTURE_ID, "API_FOOTBALL"))
                .thenReturn(List.of(
                        previousEvent("red-first", 276L, EventType.RED_CARD, 60),
                        previousEvent("red-second", 276L, EventType.RED_CARD, 62)));
        expectResponse(redCancellationResponse(true));

        provider.pollFixture(FIXTURE_ID);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(EventType.YELLOW_CARD, captor.getValue().eventType());
        assertNull(captor.getValue().supersedesExternalEventId());
    }

    private PlayerMatchEvent previousEvent(
            String externalEventId, long externalPlayerId, EventType eventType, int minute) {
        PlayerMatchEvent event = mock(PlayerMatchEvent.class);
        when(event.getProvider()).thenReturn("API_FOOTBALL");
        when(event.getExternalEventId()).thenReturn(externalEventId);
        when(event.getFixture()).thenReturn(fixture);
        when(event.getExternalPlayerId()).thenReturn(externalPlayerId);
        when(event.getExternalTeamId()).thenReturn(50L);
        when(event.getPlayerName()).thenReturn("Player " + externalPlayerId);
        when(event.getEventType()).thenReturn(eventType);
        when(event.getMinute()).thenReturn(minute);
        return event;
    }

    private void expectResponse(String body) {
        server.expect(once(), requestTo("/fixtures/events?fixture=1208037"))
                .andExpect(method(GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private String redCancellationResponse(boolean includeYellowCard) {
        String yellowCard = includeYellowCard
                ? """
                    {
                      "time": {"elapsed": 61, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 276, "name": "E. Haaland"},
                      "assist": {"id": null, "name": null},
                      "type": "Card",
                      "detail": "Yellow Card",
                      "comments": null
                    },
                  """
                : "";
        return """
                {
                  "errors": [],
                  "response": [
                    %s
                    {
                      "time": {"elapsed": 61, "extra": null},
                      "team": {"id": 50, "name": "Manchester City"},
                      "player": {"id": 276, "name": "E. Haaland"},
                      "assist": {"id": null, "name": null},
                      "type": "Var",
                      "detail": "Red card cancelled",
                      "comments": null
                    }
                  ]
                }
                """.formatted(yellowCard);
    }
}
