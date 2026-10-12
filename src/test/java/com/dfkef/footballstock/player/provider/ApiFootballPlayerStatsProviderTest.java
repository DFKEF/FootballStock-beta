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
import org.junit.jupiter.params.provider.CsvSource;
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
    @DisplayName("무출전 기록도 팀·대회 문맥과 원본 null 평점을 보존한다")
    void preservesCompetitionContextWithoutAppearances() {
        expectSuccessfulResponse(7094L, 2016, responseWithStatistics(7094L, 2016,
                observedStatistics(159L, 3L, 0, 0, "0", "null")));

        SeasonCompetitionStats result = provider.fetchSeasonStats(7094L, 2016).getFirst();

        assertAll(
                () -> assertEquals(159L, result.teamId()),
                () -> assertEquals(3L, result.leagueId()),
                () -> assertEquals(0, result.appearances()),
                () -> assertEquals(0, result.lineups()),
                () -> assertEquals(0, result.minutes()),
                () -> assertNull(result.avgRatingMilli())
        );
    }

    @ParameterizedTest(name = "minutes={0}")
    @ValueSource(strings = {"missing", "null"})
    @DisplayName("시간 누락과 null을 명시적인 0분으로 바꾸지 않는다")
    void preservesMissingMinutes(String variant) {
        String statistics = observedStatistics(47L, 531L, 1, 0, "null", "null");
        if (variant.equals("missing")) {
            statistics = statistics.replace("\"minutes\": null,", "");
        }
        expectSuccessfulResponse(265826L, 2025, responseWithStatistics(265826L, 2025, statistics));

        SeasonCompetitionStats result = provider.fetchSeasonStats(265826L, 2025).getFirst();

        assertAll(
                () -> assertEquals(1, result.appearances()),
                () -> assertNull(result.minutes()),
                () -> assertNull(result.avgRatingMilli())
        );
    }

    @ParameterizedTest(name = "player={0}, appearances={3}, minutes={5}")
    @CsvSource({
            "7094, 159, 78, 2, 0, 4, 2016",
            "7094, 159, 81, 1, 0, 0, 2016",
            "367636, 99, 66, 1, 1, 90, 2024"
    })
    @DisplayName("Kurt의 짧은 출전·0분 출전과 자케의 90분 평점 결측을 원본대로 전달한다")
    void preservesObservedAppearancesWithoutRating(long playerId, long teamId, long leagueId,
            int appearances, int lineups, int minutes, int season) {
        // 관찰한 시즌 통계의 판단 필드만 고정한다. 대회·팀 표시명은 이 테스트에서 사용하지 않는다.
        expectSuccessfulResponse(playerId, season, responseWithStatistics(playerId, season,
                observedStatistics(teamId, leagueId, appearances, lineups,
                        Integer.toString(minutes), "null")));

        SeasonCompetitionStats result = provider.fetchSeasonStats(playerId, season).getFirst();

        assertAll(
                () -> assertEquals(teamId, result.teamId()),
                () -> assertEquals(leagueId, result.leagueId()),
                () -> assertEquals(appearances, result.appearances()),
                () -> assertEquals(lineups, result.lineups()),
                () -> assertEquals(minutes, result.minutes()),
                () -> assertNull(result.avgRatingMilli())
        );
    }

    @ParameterizedTest(name = "appearences={0}")
    @ValueSource(strings = {"missing", "null"})
    @DisplayName("출전 수가 없는 자료를 확인된 무출전이나 빈 통계로 바꾸지 않는다")
    void rejectsUnknownAppearanceCount(String variant) {
        String statistics = observedStatistics(50L, 39L, 0, 0, "0", "null");
        statistics = variant.equals("missing")
                ? statistics.replace("\"appearences\": 0,", "")
                : statistics.replace("\"appearences\": 0", "\"appearences\": null");
        expectSuccessfulResponse(276L, 2024, responseWithStatistics(276L, 2024, statistics));

        assertThrows(IllegalStateException.class, () -> provider.fetchSeasonStats(276L, 2024));
    }

    @ParameterizedTest(name = "rating={0}")
    @ValueSource(strings = {"0", "\"0\""})
    @DisplayName("실제 0점은 평점 결측과 구분한다")
    void preservesActualZeroRating(String rating) {
        expectSuccessfulResponse(276L, 2024, responseWithStatistics(276L, 2024,
                observedStatistics(50L, 39L, 1, 1, "90", rating)));

        assertEquals(0, provider.fetchSeasonStats(276L, 2024).getFirst().avgRatingMilli());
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

    private String observedStatistics(long teamId, long leagueId, int appearances, int lineups,
            String minutes, String rating) {
        return """
                {
                  "team": {"id": %d}, "league": {"id": %d},
                  "games": {"appearences": %d, "lineups": %d, "minutes": %s, "rating": %s},
                  "goals": {"total": 0, "assists": null},
                  "cards": {"red": 0, "yellowred": 0}
                }
                """.formatted(teamId, leagueId, appearances, lineups, minutes, rating);
    }
}
