package com.dfkef.footballstock.feed.provider;

import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.provider.MatchStatProvider.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import tools.jackson.databind.ObjectMapper;

class ReplayProviderTest {

    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");

    private Fixture fixture;
    private FixtureRepository fixtureRepository;
    private EventIngestService eventIngestService;
    private ReplayMatchStatProvider matchStatProvider;
    private BotContextFactory botContextFactory;
    private ReplayFixtureFileReader fixtureFileReader;
    private ReplayProvider provider;

    @BeforeEach
    void setUp() {
        fixture = mock(Fixture.class);
        fixtureRepository = mock(FixtureRepository.class);
        eventIngestService = mock(EventIngestService.class);
        matchStatProvider = mock(ReplayMatchStatProvider.class);
        botContextFactory = mock(BotContextFactory.class);
        fixtureFileReader = mock(ReplayFixtureFileReader.class);
        provider = new ReplayProvider(
                fixtureRepository,
                eventIngestService,
                matchStatProvider,
                botContextFactory,
                fixtureFileReader,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );

        when(fixture.getExternalFixtureId()).thenReturn("1208037");
        when(fixtureRepository.findById(1L)).thenReturn(Optional.of(fixture));
        when(matchStatProvider.readFromFixtureFile("1208037.json"))
                .thenReturn(List.of(new StatLine(
                        276L, 50L, 90, 1, 0, 8_100, 0, MatchSide.HOME)));
    }

    @Test
    @DisplayName("리플레이 시작은 경기를 LIVE로 열고 팀만 공급하며 평점은 null로 둔다")
    void startsLiveAndSuppliesTeamWithoutRating() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture(""));

        provider.start(1L, 30);

        InOrder order = inOrder(fixture, fixtureRepository, botContextFactory);
        order.verify(fixture).markLive();
        order.verify(fixtureRepository).save(fixture);
        order.verify(botContextFactory).updateRating(1L, 276L, 50L, null, NOW);
        verifyNoMoreInteractions(botContextFactory);
    }

    @Test
    @DisplayName("마지막 이벤트 발사 후 FT 처리와 경기별 메모리 정리를 한 번만 수행한다")
    void finishesAndClearsMemoryAfterLastEvent() {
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
        order.verify(botContextFactory).clearFixture(1L);
        verify(eventIngestService, times(1)).onFullTime(1L);
        verify(botContextFactory, times(1)).clearFixture(1L);
    }

    @Test
    @DisplayName("FT 처리가 실패해도 리플레이의 경기별 메모리는 정리한다")
    void clearsMemoryEvenWhenFullTimeFails() {
        when(fixtureFileReader.read("1208037.json"))
                .thenReturn(replayFixture(""));
        doThrow(new IllegalStateException("full time failed"))
                .when(eventIngestService).onFullTime(1L);
        provider.start(1L, 30);

        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                provider::tick
        );

        verify(botContextFactory).clearFixture(1L);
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
