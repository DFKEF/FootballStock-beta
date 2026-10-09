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

import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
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
    private BotInputLifecycle botInputLifecycle;
    private ReplayFixtureFileReader fixtureFileReader;
    private SimpMessagingTemplate messagingTemplate;
    private ReplayProvider provider;
    private Clock clock;

    @BeforeEach
    void setUp() {
        fixture = mock(Fixture.class);
        fixtureRepository = mock(FixtureRepository.class);
        eventIngestService = mock(EventIngestService.class);
        statIngestService = mock(StatIngestService.class);
        matchStatProvider = mock(ReplayMatchStatProvider.class);
        botInputLifecycle = mock(BotInputLifecycle.class);
        fixtureFileReader = mock(ReplayFixtureFileReader.class);
        messagingTemplate = mock(SimpMessagingTemplate.class);
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW);
        provider = new ReplayProvider(
                fixtureRepository,
                eventIngestService,
                statIngestService,
                matchStatProvider,
                botInputLifecycle,
                fixtureFileReader,
                clock,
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
        verifyNoInteractions(botInputLifecycle);
    }

    @Test
    @DisplayName("재생 시작을 기준으로 배속 시간을 계산하고 평점·이벤트를 순서대로 한 번 공급한다")
    void suppliesInputsAtRelativeReplayTimeRatherThanHistoricalKickoff() {
        var root = (tools.jackson.databind.node.ObjectNode) replayFixture("""
                {"externalEventId":"goal-12","eventType":"GOAL","minute":12}
                """);
        var snapshots = root.putArray("ratingSnapshots");
        for (int index = 1; index <= 2; index++) {
            var snapshot = snapshots.addObject();
            snapshot.put("ratingSnapshotId", "relative-" + index);
            snapshot.put("minute", index * 5);
            snapshot.set("stats", root.path("stats"));
        }
        when(fixtureFileReader.read("1208037.json")).thenReturn(root);
        provider = new ReplayProvider(fixtureRepository, eventIngestService, statIngestService,
                new ReplayMatchStatProvider(fixtureFileReader), botInputLifecycle, fixtureFileReader,
                clock, messagingTemplate);
        provider.start(1L, 30);
        provider.tick();
        assertEquals(NOW, provider.getStatus(1L).startedAt());
        assertEquals(30, provider.getStatus(1L).speed());
        verifyNoInteractions(botInputLifecycle, eventIngestService);

        when(clock.instant()).thenReturn(NOW.plusSeconds(20));
        provider.tick();
        assertEquals(10L, provider.getStatus(1L).elapsedMatchMinute());
        assertTrue(provider.getStatus(1L).running());
        assertEquals(0, provider.getStatus(1L).processedEventCount());
        InOrder order = inOrder(botInputLifecycle, eventIngestService);
        order.verify(botInputLifecycle).updateRating(1L, 276L, 50L, 8_100, "relative-1", NOW.plusSeconds(20));
        order.verify(botInputLifecycle).updateRating(1L, 276L, 50L, 8_100, "relative-2", NOW.plusSeconds(20));
        verifyNoInteractions(eventIngestService);

        when(clock.instant()).thenReturn(NOW.plusSeconds(24));
        provider.tick();
        provider.tick();
        order.verify(eventIngestService).ingest(any(NormalizedEvent.class));
        order.verify(eventIngestService).onFullTime(1L);
        order.verify(botInputLifecycle).markFixtureClosing(1L, NOW.plusSeconds(24));
        verify(eventIngestService, times(1)).onFullTime(1L);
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

        InOrder order = inOrder(eventIngestService, botInputLifecycle);
        order.verify(eventIngestService).ingest(org.mockito.ArgumentMatchers.any(NormalizedEvent.class));
        order.verify(eventIngestService).onFullTime(1L);
        order.verify(botInputLifecycle).markFixtureClosing(1L, NOW);
        verify(eventIngestService, times(1)).onFullTime(1L);
        verify(botInputLifecycle, times(1)).markFixtureClosing(1L, NOW);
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
        verify(botInputLifecycle, times(1)).markFixtureClosing(1L, NOW);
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
                realMatchStatProvider, botInputLifecycle, fixtureFileReader,
                Clock.fixed(NOW, ZoneOffset.UTC), messagingTemplate);

        provider.start(1L, 30);
        provider.tick();
        provider.tick();

        verify(botInputLifecycle, times(1)).updateRating(1L, 276L, 50L, 8_100, "replay-1", NOW);
        verify(botInputLifecycle, times(1)).updateRating(1L, 276L, 50L, 8_100, "replay-2", NOW);
        verify(eventIngestService, times(1)).onFullTime(1L);
    }

    @Test
    void excludesAbsentZeroButKeepsPlayedZeroAndTheirTeams() {
        var root = (tools.jackson.databind.node.ObjectNode) replayFixture("");
        var snapshots = root.putArray("ratingSnapshots");
        var snapshot = snapshots.addObject();
        snapshot.put("ratingSnapshotId", "zero");
        snapshot.put("minute", 0);
        var stats = snapshot.putArray("stats");
        for (int index = 0; index <= 1; index++) {
            var stat = stats.addObject();
            stat.put("externalPlayerId", 276L + index);
            stat.put("externalTeamId", 50L);
            stat.put("minutes", index * 12);
            stat.put("ratingMilli", 0);
            stat.put("teamSide", "HOME");
        }
        when(fixtureFileReader.read("1208037.json")).thenReturn(root);
        provider = new ReplayProvider(fixtureRepository, eventIngestService, statIngestService,
                new ReplayMatchStatProvider(fixtureFileReader), botInputLifecycle, fixtureFileReader,
                clock, messagingTemplate);
        provider.start(1L, 30);
        provider.tick();
        verify(botInputLifecycle).updateRating(1L, 276L, 50L, null, "zero", NOW);
        verify(botInputLifecycle).updateRating(1L, 277L, 50L, 0, "zero", NOW);
        verify(statIngestService).ingest(1L, List.of(new StatLine(
                276L, 50L, 90, 1, 0, 8_100, 0, MatchSide.HOME)));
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
