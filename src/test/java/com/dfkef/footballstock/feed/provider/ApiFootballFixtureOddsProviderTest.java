package com.dfkef.footballstock.feed.provider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ApiFootballFixtureOddsProviderTest {

    private MockRestServiceServer server;
    private ApiFootballFixtureOddsProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new ApiFootballFixtureOddsProvider(builder.build());
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    @DisplayName("첫 북메이커의 Match Winner 1X2를 milli odds로 변환한다")
    void mapsPreMatchOdds() {
        server.expect(once(), requestTo("/odds?fixture=1001"))
                .andExpect(method(GET))
                .andRespond(withSuccess("""
                        {
                          "errors": [],
                          "response": [{
                            "bookmakers": [{
                              "id": 1,
                              "name": "Bookmaker",
                              "bets": [{
                                "id": 1,
                                "name": "Match Winner",
                                "values": [
                                  {"value": "Home", "odd": "1.57"},
                                  {"value": "Draw", "odd": "4.20"},
                                  {"value": "Away", "odd": "6.50"}
                                ]
                              }]
                            }]
                          }]
                        }
                        """, MediaType.APPLICATION_JSON));

        Optional<OddsQuote> result = provider.fetchPreKickoff(fixture());

        assertEquals(new OddsQuote(1_570L, 4_200L, 6_500L), result.orElseThrow());
    }

    @Test
    @DisplayName("재시도하지 않는 4xx 응답은 odds 없음으로 확정한다")
    void treatsNonRetryableClientErrorAsMissingOdds() {
        server.expect(once(), requestTo("/odds?fixture=1001"))
                .andExpect(method(GET))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertTrue(provider.fetchPreKickoff(fixture()).isEmpty());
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
