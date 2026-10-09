package com.dfkef.footballstock.player.provider;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ApiFootballPlayerStatsProviderTest {

    private MockRestServiceServer server;
    private ApiFootballPlayerStatsProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder restClientBuilder = RestClient.builder();
        server = MockRestServiceServer.bindTo(restClientBuilder).build();
        provider = new ApiFootballPlayerStatsProvider(restClientBuilder.build());
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    @DisplayName("선수 ID로 시즌 목록을 요청하고 정수 배열을 그대로 반환한다")
    void fetchesPlayerSeasons() {
        server.expect(once(), requestTo("/players/seasons?player=276"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "errors": [],
                          "response": [2020, 2022, 2024, 2025]
                        }
                        """, MediaType.APPLICATION_JSON));

        assertEquals(List.of(2020, 2022, 2024, 2025), provider.fetchSeasons(276L));
    }

    @Test
    @DisplayName("선수와 시즌으로 요청하고 현재 구현된 시즌 통계 필드를 매핑한다")
    void mapsImplementedSeasonStatsFields() {
        expectSuccessfulResponse(276L, 2024, responseWithStatistics(
                276L,
                2024,
                standardStatistics(39, "Premier League", "7.0336").replace("\"yellowred\": 0", "\"yellowred\": 1")
        ));

        assertEquals("API_FOOTBALL", provider.providerKey());
        SeasonCompetitionStats result = provider.fetchSeasonStats(276L, 2024).getFirst();

        assertAll(
                () -> assertEquals(50L, result.teamId()),
                () -> assertEquals(39L, result.leagueId()),
                () -> assertEquals(31, result.appearances()),
                () -> assertEquals(29, result.lineups()),
                () -> assertEquals(27, result.goals()),
                () -> assertEquals(5, result.assists()),
                () -> assertEquals(7_034, result.avgRatingMilli()),
                () -> assertEquals(2, result.redCards()),
                () -> assertEquals(2556, result.minutes())
        );
    }

    @ParameterizedTest(name = "season={0}")
    @ValueSource(ints = {2021, 2025})
    @DisplayName("과거에 관찰한 무료 플랜 시즌 범위를 코드에 고정하지 않는다")
    void forwardsRequestedSeasonWithoutHardcodedPlanWindow(int season) {
        expectSuccessfulResponse(276L, season, emptyResponse(276L, season));

        assertEquals(List.of(), provider.fetchSeasonStats(276L, season));
    }

    @Test
    @DisplayName("결과가 없는 정상 응답은 빈 목록으로 반환한다")
    void returnsEmptyListForEmptyResponse() {
        expectSuccessfulResponse(276L, 2024, emptyResponse(276L, 2024));

        assertEquals(List.of(), provider.fetchSeasonStats(276L, 2024));
    }

    @Test
    @DisplayName("HTTP 오류 응답이면 실패시킨다")
    void rejectsHttpError() {
        server.expect(once(), requestTo("/players?id=276&season=2024"))
                .andExpect(method(GET))
                .andRespond(withServerError());

        assertThrows(
                IllegalStateException.class,
                () -> provider.fetchSeasonStats(276L, 2024)
        );
    }

    @Test
    @DisplayName("응답 본문이 없으면 실패시킨다")
    void rejectsMissingBody() {
        server.expect(once(), requestTo("/players?id=276&season=2024"))
                .andExpect(method(GET))
                .andRespond(withNoContent());

        assertThrows(
                IllegalStateException.class,
                () -> provider.fetchSeasonStats(276L, 2024)
        );
    }

    @Test
    @DisplayName("출전이 없고 평점도 없는 대회 조각은 건너뛴다")
    void skipsUnratedCompetitionWithoutAppearances() {
        expectSuccessfulResponse(276L, 2024, responseWithStatistics(
                276L,
                2024,
                statisticsWithoutRating().replace("\"appearences\": 31", "\"appearences\": 0")
        ));

        assertEquals(List.of(), provider.fetchSeasonStats(276L, 2024));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "null", "blank"})
    void preservesMissingRatingForListingPolicy(String variant) {
        String statistics = statisticsWithoutRating();
        if (!variant.equals("missing")) {
            statistics = statistics.replace("\"minutes\": 2556",
                    "\"minutes\": 2556, \"rating\": " + (variant.equals("null") ? "null" : "\"\""));
        }
        expectSuccessfulResponse(276L, 2024, responseWithStatistics(276L, 2024, statistics));
        SeasonCompetitionStats result = provider.fetchSeasonStats(276L, 2024).getFirst();
        assertEquals(31, result.appearances());
        assertNull(result.avgRatingMilli());
    }

    @Test
    @DisplayName("HTTP 200 응답에 API 오류가 담겨 있으면 실패시킨다")
    void rejectsApiErrorEnvelope() {
        expectSuccessfulResponse(276L, 2024, """
                {
                  "get": "players",
                  "parameters": {"id": "276", "season": "2024"},
                  "errors": {"season": "Free plan access error"},
                  "results": 0,
                  "paging": {"current": 1, "total": 1},
                  "response": []
                }
                """);

        assertThrows(
                IllegalStateException.class,
                () -> provider.fetchSeasonStats(276L, 2024)
        );
    }

    @Test
    @DisplayName("평점 문자열이 숫자가 아니면 0으로 대체하지 않고 실패시킨다")
    void rejectsInvalidRating() {
        expectSuccessfulResponse(276L, 2024, responseWithStatistics(
                276L,
                2024,
                standardStatistics(39, "Premier League", "not-a-number")
        ));

        assertThrows(
                IllegalStateException.class,
                () -> provider.fetchSeasonStats(276L, 2024)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "null"})
    @DisplayName("팀 ID가 0으로 읽히는 시즌 기록은 제외하고 정상 기록은 유지한다")
    void skipsSeasonStatsWithZeroTeamId(String teamId) {
        String validStatistics = standardStatistics(140, "La Liga", "7.033333");
        String invalidStatistics = statisticsWithoutRating()
                .replace("\"id\": 50", "\"id\": " + teamId);
        expectSuccessfulResponse(433396L, 2024, responseWithStatistics(
                433396L, 2024, validStatistics + "," + invalidStatistics));

        List<SeasonCompetitionStats> result = provider.fetchSeasonStats(433396L, 2024);

        assertEquals(1, result.size());
        assertEquals(50L, result.getFirst().teamId());
        assertEquals(140L, result.getFirst().leagueId());
    }

    private void expectSuccessfulResponse(long playerId, int season, String body) {
        server.expect(once(), requestTo("/players?id=" + playerId + "&season=" + season))
                .andExpect(method(GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private String responseWithStatistics(long playerId, int season, String statistics) {
        return """
                {
                  "get": "players",
                  "parameters": {"id": "%d", "season": "%d"},
                  "errors": [],
                  "results": 1,
                  "paging": {"current": 1, "total": 1},
                  "response": [
                    {
                      "player": {"id": %d, "name": "Erling Haaland"},
                      "statistics": [%s]
                    }
                  ]
                }
                """.formatted(playerId, season, playerId, statistics);
    }

    private String emptyResponse(long playerId, int season) {
        return """
                {
                  "get": "players",
                  "parameters": {"id": "%d", "season": "%d"},
                  "errors": [],
                  "results": 0,
                  "paging": {"current": 1, "total": 1},
                  "response": []
                }
                """.formatted(playerId, season);
    }

    private String standardStatistics(long leagueId, String leagueName, String rating) {
        return """
                {
                  "team": {"id": 50, "name": "Manchester City"},
                  "league": {
                    "id": %d,
                    "name": "%s",
                    "country": "England",
                    "type": "League",
                    "season": 2024
                  },
                  "games": {
                    "appearences": 31,
                    "lineups": 29,
                    "minutes": 2556,
                    "rating": "%s"
                  },
                  "goals": {"total": 27, "assists": 5},
                  "cards": {"yellow": 1, "yellowred": 0, "red": 1}
                }
                """.formatted(leagueId, leagueName, rating);
    }

    private String statisticsWithoutRating() {
        return """
                {
                  "team": {"id": 50, "name": "Manchester City"},
                  "league": {
                    "id": 39,
                    "name": "Premier League",
                    "country": "England",
                    "type": "League",
                    "season": 2024
                  },
                  "games": {
                    "appearences": 31,
                    "lineups": 29,
                    "minutes": 2556
                  },
                  "goals": {"total": 27, "assists": 5},
                  "cards": {"yellow": 1, "yellowred": 0, "red": 1}
                }
                """;
    }
}
