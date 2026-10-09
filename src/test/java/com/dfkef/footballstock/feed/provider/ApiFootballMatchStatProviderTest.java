package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ApiFootballMatchStatProviderTest {

    private final ApiFootballMatchStatProvider provider = new ApiFootballMatchStatProvider();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("외부 팀 ID로 홈·원정을 정하고 API 평점을 milli 값으로 변환한다")
    void mapsPlayersWithTheirFixtureSide() {
        var playerStats = objectMapper.readTree("""
                [{
                  "team": {"id": 50, "name": "Manchester City"},
                  "players": [{
                    "player": {"id": 306, "name": "Erling Haaland"},
                    "statistics": [{
                      "games": {"minutes": 90, "rating": "7.35"},
                      "goals": {"total": 2, "assists": 1},
                      "cards": {"red": 0}
                    }]
                  }]
                }, {
                  "team": {"id": 42, "name": "Arsenal"},
                  "players": [{
                    "player": {"id": 307, "name": "Player"},
                    "statistics": [{
                      "games": {"minutes": 12, "rating": null},
                      "goals": {"total": 0, "assists": 0},
                      "cards": {"red": 0}
                    }]
                  }]
                }]
                """);

        var result = provider.normalize(fixture(), playerStats);
        assertEquals("API_FOOTBALL", provider.providerKey());

        assertEquals(2, result.size());
        assertEquals(MatchSide.HOME, result.get(0).teamSide());
        assertEquals(7_350, result.get(0).ratingMilli());
        assertEquals(MatchSide.AWAY, result.get(1).teamSide());
        assertNull(result.get(1).ratingMilli());
    }

    @Test
    @DisplayName("스탯의 외부 팀 ID가 경기 양 팀과 다르면 배당 방향을 추측하지 않는다")
    void rejectsPlayerStatsFromAnUnrelatedTeam() {
        var playerStats = objectMapper.readTree("""
                [{"team": {"id": 99}, "players": []}]
                """);

        assertThrows(IllegalStateException.class,
                () -> provider.normalize(fixture(), playerStats));
    }

    private Fixture fixture() {
        return Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId("1001")
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(50L)
                .homeTeam("Manchester City")
                .awayExternalTeamId(42L)
                .awayTeam("Arsenal")
                .kickoffAt(Instant.parse("2026-09-08T15:00:00Z"))
                .status(FixtureStatus.SCHEDULED)
                .build();
    }
}
