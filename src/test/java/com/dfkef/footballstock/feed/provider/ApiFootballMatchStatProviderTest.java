package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

    @ParameterizedTest
    @ValueSource(longs = {0, 99})
    @DisplayName("스탯의 외부 팀 ID가 경기 양 팀과 다르면 배당 방향을 추측하지 않는다")
    void rejectsPlayerStatsFromAnUnrelatedTeam(long externalTeamId) {
        var playerStats = objectMapper.readTree("""
                [{"team": {"id": %d}, "players": []}]
                """.formatted(externalTeamId));

        assertThrows(IllegalStateException.class,
                () -> provider.normalize(fixture(), playerStats));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 12})
    @DisplayName("선수 ID 0은 출전 시간과 관계없이 정상 선수와 함께 원본 통계를 보존한다")
    void preservesZeroPlayerIdAlongsideValidPlayer(int minutes) {
        // 장애 응답의 0 ID·0 평점 형태와 기존 정상 선수 입력을 함께 변환한다.
        var playerStats = objectMapper.readTree("""
                [{"team": {"id": 50}, "players": [{
                  "player": {"id": 306, "name": "Test player"},
                  "statistics": [{
                    "games": {"minutes": 90, "rating": "7.35"},
                    "goals": {"total": 2, "assists": 1}, "cards": {"red": 0}
                  }]
                }]}, {"team": {"id": 42}, "players": [{
                  "player": {"id": 0, "name": "Joselillo Gaitán", "photo": null},
                  "statistics": [{
                    "games": {"minutes": %d, "rating": "0"},
                    "goals": {"total": 0, "assists": 0}, "cards": {"red": 0}
                  }]
                }]}]
                """.formatted(minutes));

        var result = provider.normalize(fixture(), playerStats);

        assertEquals(List.of(
                new StatLine(306L, 50L, 90, 2, 1, 7_350, 0, MatchSide.HOME),
                new StatLine(0L, 42L, minutes, 0, 0, 0, 0, MatchSide.AWAY)), result);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"id\":null}", "{\"id\":\"0\"}", "{\"id\":-1}"})
    @DisplayName("누락·null·문자열·음수 선수 ID를 숫자 0으로 대체하지 않는다")
    void rejectsInvalidPlayerId(String playerJson) {
        var playerStats = objectMapper.readTree("""
                [{"team": {"id": 50}, "players": [{
                  "player": %s,
                  "statistics": [{"games": {"minutes": 90, "rating": "6.6"}}]
                }]}]
                """.formatted(playerJson));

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
