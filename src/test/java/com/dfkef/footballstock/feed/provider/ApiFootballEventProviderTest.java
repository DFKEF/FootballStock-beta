package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(OutputCaptureExtension.class)
class ApiFootballEventProviderTest {

    private static final long FIXTURE_ID = 10L;

    private Fixture fixture;
    private PlayerMatchEventRepository eventRepository;
    private EventIngestService eventIngestService;
    private ApiFootballEventProvider provider;

    @BeforeEach
    void setUp() {
        fixture = mock(Fixture.class);
        eventRepository = mock(PlayerMatchEventRepository.class);
        eventIngestService = mock(EventIngestService.class);
        provider = new ApiFootballEventProvider(eventRepository, eventIngestService);

        when(fixture.getId()).thenReturn(FIXTURE_ID);
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(FIXTURE_ID, "API_FOOTBALL"))
                .thenReturn(List.of());
    }

    @Test
    @DisplayName("응답의 team.id를 정규화 이벤트의 외부 팀 ID로 보존한다")
    void mapsExternalTeamId() {
        JsonNode events = eventsOf("""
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

        provider.ingestSnapshot(FIXTURE_ID, events);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(50L, captor.getValue().externalTeamId());
    }

    @Test
    @DisplayName("Own Goal과 Missed Penalty만 경고 후 건너뛰고 나머지 이벤트는 수집한다")
    void skipsUnsupportedGoalDetailsWithoutLosingOtherEvents(CapturedOutput output) {
        JsonNode events = eventsOf("""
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

        provider.ingestSnapshot(FIXTURE_ID, events);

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
        stubActiveEvents(
                        previousEvent(goalEventId, 276L, EventType.GOAL, 67),
                        previousEvent(assistEventId, 277L, EventType.ASSIST, 67));
        JsonNode events = eventsOf("""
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

        provider.ingestSnapshot(FIXTURE_ID, events);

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
    @DisplayName("취소가 아닌 일반 VAR 원문은 수집 대상에서 제외한다")
    void ignoresRawVarEventThatDoesNotCancelAnEvent() {
        JsonNode events = eventsOf("""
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

        provider.ingestSnapshot(FIXTURE_ID, events);

        verifyNoInteractions(eventIngestService);
    }

    @Test
    @DisplayName("레드 취소와 1분 안의 새 옐로가 유일하면 옐로가 레드를 정정한다")
    void treatsUniqueNearbyYellowAsCardCorrection() {
        stubActiveEvents(previousEvent("red-old", 276L, EventType.RED_CARD, 60));
        JsonNode events = eventsOf(redCancellationResponse(true));

        provider.ingestSnapshot(FIXTURE_ID, events);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(EventType.YELLOW_CARD, captor.getValue().eventType());
        assertEquals("red-old", captor.getValue().supersedesExternalEventId());
    }

    @Test
    @DisplayName("레드 취소에 대응하는 새 옐로가 없으면 VAR_CANCEL이 레드를 정정한다")
    void createsVarCancellationWhenCardCorrectionIsAbsent() {
        stubActiveEvents(previousEvent("red-old", 276L, EventType.RED_CARD, 60));
        JsonNode events = eventsOf(redCancellationResponse(false));

        provider.ingestSnapshot(FIXTURE_ID, events);

        ArgumentCaptor<NormalizedEvent> captor = ArgumentCaptor.forClass(NormalizedEvent.class);
        verify(eventIngestService).ingest(captor.capture());
        assertEquals(EventType.VAR_CANCEL, captor.getValue().eventType());
        assertEquals("red-old", captor.getValue().supersedesExternalEventId());
    }

    @Test
    @DisplayName("레드 취소에 대응하는 옐로 후보가 둘이면 임의의 카드를 정정하지 않는다")
    void doesNotChooseAmbiguousCardCorrection() {
        stubActiveEvents(
                        previousEvent("red-first", 276L, EventType.RED_CARD, 60),
                        previousEvent("red-second", 276L, EventType.RED_CARD, 62));
        JsonNode events = eventsOf(redCancellationResponse(true));

        provider.ingestSnapshot(FIXTURE_ID, events);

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

    private void stubActiveEvents(PlayerMatchEvent... events) {
        when(eventRepository.findActiveEventsByFixtureIdAndProvider(FIXTURE_ID, "API_FOOTBALL"))
                .thenReturn(List.of(events));
    }

    /**
     * API 응답 본문에서 이벤트 배열만 꺼낸다.
     * 경기 조회는 스케줄러 쪽 통합 폴링으로 옮겨졌고, 이 provider는 배열만 받아 정규화한다.
     */
    private JsonNode eventsOf(String body) {
        return new ObjectMapper().readTree(body).path("response");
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
