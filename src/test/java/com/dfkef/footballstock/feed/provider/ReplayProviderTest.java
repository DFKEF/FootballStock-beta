package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.StatIngestService;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.mockito.InOrder;
import tools.jackson.databind.ObjectMapper;

class ReplayProviderTest {

    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");

    private Fixture fixture;
    private FixtureRepository fixtureRepository;
    private EventIngestService eventIngestService;
    private StatIngestService statIngestService;
    private ReplayMatchStatProvider matchStatProvider;
    private BotContextFactory botContextFactory;
    private ReplayFixtureFileReader fixtureFileReader;
    private SimpMessagingTemplate messagingTemplate;
    private ReplayProvider provider;

    @BeforeEach
    void setUp() {
        fixture = mock(Fixture.class);
        fixtureRepository = mock(FixtureRepository.class);
        eventIngestService = mock(EventIngestService.class);
        statIngestService = mock(StatIngestService.class);
        matchStatProvider = mock(ReplayMatchStatProvider.class);
        botContextFactory = mock(BotContextFactory.class);
        fixtureFileReader = mock(ReplayFixtureFileReader.class);
        messagingTemplate = mock(SimpMessagingTemplate.class);
        provider = new ReplayProvider(
                fixtureRepository,
                eventIngestService,
                statIngestService,
                matchStatProvider,
                botContextFactory,
                fixtureFileReader,
                Clock.fixed(NOW, ZoneOffset.UTC),
                messagingTemplate
        );

        when(fixture.getExternalFixtureId()).thenReturn("1208037");
        when(fixtureRepository.findById(1L)).thenReturn(Optional.of(fixture));
        when(matchStatProvider.readFromFixtureFile("1208037.json"))
                .thenReturn(List.of(new StatLine(
                        276L, 50L, 90, 1, 0, 8_100, 0, MatchSide.HOME)));
    }

    @Test
    @DisplayName("리플레이 시작은 경기를 LIVE로 열고 JSON 평점 큐를 등록한다")
    void startsLiveAndRegistersRatingQueue() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture(""));

        provider.start(1L, 30);

        InOrder order = inOrder(fixture, fixtureRepository);
        order.verify(fixture).markLive();
        order.verify(fixtureRepository).save(fixture);
        verifyNoInteractions(botContextFactory);
    }

    @Test
    @DisplayName("재생 상태는 배속과 경과 경기 분, 처리한 이벤트 수를 반환한다")
    void reportsRunningReplayStatus() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture("""
                        {
                          "externalEventId": "1208037|0|GOAL",
                          "eventType": "GOAL",
                          "minute": 0
                        },
                        {
                          "externalEventId": "1208037|12|ASSIST",
                          "eventType": "ASSIST",
                          "minute": 12
                        }
                        """));

        provider.start(1L, 30);
        provider.tick();

        var status = provider.getStatus(1L);
        assertTrue(status.running());
        assertEquals(30, status.speed());
        assertEquals(NOW, status.startedAt());
        assertEquals(0L, status.elapsedMatchMinute());
        assertEquals(1, status.processedEventCount());
        assertEquals(2, status.totalEventCount());
    }

    @Test
    @DisplayName("이벤트·평점 큐가 끝나면 최종 스탯을 저장하고 FT closing을 한 번만 표시한다")
    void finishesAndMarksClosingAfterBothQueuesEnd() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture("""
                        {
                          "externalEventId": "1208037|0|GOAL",
                          "externalPlayerId": 276,
                          "externalTeamId": 50,
                          "playerName": "E. Haaland",
                          "eventType": "GOAL",
                          "minute": 0,
                          "supersedesExternalEventId": null
                        }
                        """));

        provider.start(1L, 30);
        provider.tick();
        provider.tick();

        InOrder order = inOrder(eventIngestService, botContextFactory);
        order.verify(eventIngestService).ingest(org.mockito.ArgumentMatchers.any(NormalizedEvent.class));
        order.verify(eventIngestService).onFullTime(1L);
        order.verify(botContextFactory).markFixtureClosing(1L, NOW);
        verify(eventIngestService, times(1)).onFullTime(1L);
        verify(botContextFactory, times(1)).markFixtureClosing(1L, NOW);
    }

    @Test
    @DisplayName("FT 처리가 실패하면 세션을 유지해 다음 틱에서 다시 시도한다")
    void retriesFullTimeWithoutLosingReplaySession() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture(""));
        doThrow(new IllegalStateException("full time failed"))
                .doNothing()
                .when(eventIngestService).onFullTime(1L);
        provider.start(1L, 30);

        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                provider::tick
        );
        provider.tick();

        verify(eventIngestService, times(2)).onFullTime(1L);
        verify(botContextFactory, times(1)).markFixtureClosing(1L, NOW);
    }

    @Test
    @DisplayName("최종 스탯 저장이 실패하면 같은 입력을 다음 틱에서 다시 저장하고 FT를 처리한다")
    void retriesFinalStatsWithoutLosingReplaySession() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture(""));
        doThrow(new IllegalStateException("stat save failed"))
                .doNothing()
                .when(statIngestService).ingest(1L, List.of(new StatLine(
                        276L, 50L, 90, 1, 0, 8_100, 0, MatchSide.HOME)));
        provider.start(1L, 30);

        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                provider::tick
        );
        provider.tick();

        verify(statIngestService, times(2)).ingest(1L, List.of(new StatLine(
                276L, 50L, 90, 1, 0, 8_100, 0, MatchSide.HOME)));
        verify(eventIngestService).onFullTime(1L);
    }

    @Test
    @DisplayName("이벤트 저장이 실패하면 같은 사건을 다음 틱에서 다시 시도한다")
    void retriesFailedEventWithoutLosingReplayInput() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture("""
                        {
                          "externalEventId": "1208037|0|GOAL",
                          "externalPlayerId": 276,
                          "externalTeamId": 50,
                          "playerName": "E. Haaland",
                          "eventType": "GOAL",
                          "minute": 0,
                          "supersedesExternalEventId": null
                        }
                        """));
        doThrow(new IllegalStateException("event save failed"))
                .doNothing()
                .when(eventIngestService).ingest(any(NormalizedEvent.class));
        provider.start(1L, 30);

        provider.tick();
        provider.tick();

        verify(eventIngestService, times(2)).ingest(any(NormalizedEvent.class));
        verify(eventIngestService).onFullTime(1L);
    }

    @Test
    @DisplayName("리플레이 JSON의 서로 다른 평점 스냅샷 ID를 각각 한 번 공급한다")
    void forwardsExplicitSnapshotIdsFromReplayJson() {
        tools.jackson.databind.node.ObjectNode root =
                (tools.jackson.databind.node.ObjectNode) replayFixture("");
        tools.jackson.databind.node.ArrayNode snapshots = root.putArray("ratingSnapshots");
        for (int index = 1; index <= 2; index++) {
            tools.jackson.databind.node.ObjectNode snapshot = snapshots.addObject();
            snapshot.put("ratingSnapshotId", "replay-" + index);
            snapshot.put("minute", 0);
            snapshot.set("stats", root.path("stats"));
        }
        when(fixtureFileReader.read("1208037.json")).thenReturn(root);
        ReplayMatchStatProvider realMatchStatProvider = new ReplayMatchStatProvider(fixtureFileReader);
        provider = new ReplayProvider(fixtureRepository, eventIngestService, statIngestService,
                realMatchStatProvider, botContextFactory, fixtureFileReader,
                Clock.fixed(NOW, ZoneOffset.UTC), messagingTemplate);

        provider.start(1L, 30);
        provider.tick();
        provider.tick();

        verify(botContextFactory, times(1)).updateRating(1L, 276L, 50L, 8_100, "replay-1", NOW);
        verify(botContextFactory, times(1)).updateRating(1L, 276L, 50L, 8_100, "replay-2", NOW);
        verify(eventIngestService, times(1)).onFullTime(1L);
    }

    private tools.jackson.databind.JsonNode replayFixture(String events) {
        return new ObjectMapper().readTree("""
                {
                  "externalFixtureId": "1208037",
                  "competition": "Premier League",
                  "homeTeam": "Manchester City",
                  "awayTeam": "Arsenal",
                  "kickoffAt": "2024-08-24T14:00:00Z",
                  "odds": {
                    "homeWinOddsMilli": 1500,
                    "drawOddsMilli": 4500,
                    "awayWinOddsMilli": 7000
                  },
                  "events": [%s],
                  "stats": [
                    {
                      "externalPlayerId": 276,
                      "externalTeamId": 50,
                      "minutes": 90,
                      "goals": 1,
                      "assists": 0,
                      "ratingMilli": 8100,
                      "redCards": 0,
                      "teamSide": "HOME"
                    }
                  ]
                }
                """.formatted(events));
    }
}
