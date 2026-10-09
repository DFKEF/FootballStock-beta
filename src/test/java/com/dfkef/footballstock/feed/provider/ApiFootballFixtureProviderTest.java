package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ApiFootballFixtureProviderTest {

    @Test
    void rejectsMissingCandidateArrayInsteadOfReturningNoTeams() {
        server.expect(once(), requestTo("/players/squads?player=1"))
                .andRespond(withSuccess("{\"errors\":[]}", MediaType.APPLICATION_JSON));

        assertThrows(IllegalStateException.class, () -> provider.fetchCandidateTeams(1L));
    }

    private MockRestServiceServer server;
    private ApiFootballFixtureProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new ApiFootballFixtureProvider(builder.build());
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "NS, SCHEDULED",
            "SUSP, LIVE",
            "INT, LIVE",
            "AET, FINISHED",
            "PEN, FINISHED",
            "PST, VOID",
            "CANC, VOID"
    })
    @DisplayName("통합 fixture 응답의 외부 상태를 폴링·정산용 내부 상태로 변환한다")
    void mapsFixtureLifecycleStatus(String externalStatus, FixtureStatus expectedStatus) {
        server.expect(once(), requestTo("/fixtures?ids=1001"))
                .andExpect(method(GET))
                .andRespond(withSuccess(response(externalStatus), MediaType.APPLICATION_JSON));

        var snapshot = provider.fetchByIds(List.of("1001")).get("1001");

        assertEquals(expectedStatus, snapshot.status());
        assertEquals(39L, snapshot.externalCompetitionId());
        assertEquals(50L, snapshot.homeExternalTeamId());
        assertEquals(42L, snapshot.awayExternalTeamId());
    }

    @Test
    @DisplayName("경기 21개는 외부 API에 20개와 1개로 나누어 요청한다")
    void splitsTwentyOneFixturesIntoTwentyAndOne() {
        // Given: 한 폴링 회차에 서로 다른 경기 번호 21개가 들어온다.
        List<String> fixtureIdList = IntStream.rangeClosed(1001, 1021)
                .mapToObj(String::valueOf)
                .toList();
        List<String> firstBatch = fixtureIdList.subList(0, 20);
        List<String> secondBatch = fixtureIdList.subList(20, 21);
        server.expect(once(), requestTo("/fixtures?ids=" + String.join("-", firstBatch)))
                .andExpect(method(GET))
                .andRespond(withSuccess(response("1H", firstBatch), MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo("/fixtures?ids=" + secondBatch.getFirst()))
                .andExpect(method(GET))
                .andRespond(withSuccess(response("1H", secondBatch), MediaType.APPLICATION_JSON));

        // When: 실제 provider의 묶음 조회를 실행한다.
        var snapshotMap = provider.fetchByIds(fixtureIdList);

        // Then: 두 응답의 경기 21개가 빠짐없이 합쳐진다.
        assertEquals(21, snapshotMap.size());
    }

    @Test
    @DisplayName("팀의 다음 경기를 조회하고 요청한 UTC 날짜 범위만 반환한다")
    void fetchesUpcomingFixturesWithoutGuessingSeason() {
        server.expect(once(), requestTo("/fixtures?team=50&next=20"))
                .andExpect(method(GET))
                .andRespond(withSuccess(response("NS"), MediaType.APPLICATION_JSON));

        var snapshotList = provider.fetchUpcomingByTeam(
                50L,
                LocalDate.of(2026, 9, 9),
                LocalDate.of(2026, 9, 14));

        assertEquals(List.of(), snapshotList);
    }

    private String response(String status) {
        return response(status, List.of("1001"));
    }

    private String response(String status, List<String> fixtureIdList) {
        String fixtureList = fixtureIdList.stream()
                .map(fixtureId -> """
                        {
                          "fixture": {
                            "id": %s,
                            "date": "2026-09-08T15:00:00Z",
                            "status": {"short": "%s"}
                          },
                          "league": {"id": 39, "name": "Premier League"},
                          "teams": {
                            "home": {"id": 50, "name": "Manchester City"},
                            "away": {"id": 42, "name": "Arsenal"}
                          },
                          "events": [],
                          "players": []
                        }
                        """.formatted(fixtureId, status))
                .collect(java.util.stream.Collectors.joining(","));
        return """
                {
                  "errors": [],
                  "response": [%s]
                }
                """.formatted(fixtureList);
    }
}
