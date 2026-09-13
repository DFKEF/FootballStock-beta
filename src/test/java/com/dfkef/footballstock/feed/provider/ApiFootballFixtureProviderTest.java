package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ApiFootballFixtureProviderTest {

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

    private String response(String status) {
        return """
                {
                  "errors": [],
                  "response": [{
                    "fixture": {
                      "id": 1001,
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
                  }]
                }
                """.formatted(status);
    }
}
