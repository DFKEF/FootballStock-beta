package com.dfkef.footballstock.player.provider;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ApiFootballListingDataProviderTest {

    private MockRestServiceServer server;
    private ApiFootballListingDataProvider provider;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        provider = new ApiFootballListingDataProvider(builder.build());
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @Test
    @DisplayName("현재 사용 중인 상장 데이터 provider 식별자를 반환한다")
    void returnsProviderKey() {
        assertEquals("API_FOOTBALL", provider.providerKey());
    }

    @Test
    @DisplayName("팀 ID·이름·로고·국가대표 여부를 TeamInfo로 매핑한다")
    void mapsTeamInfo() {
        expectJson("/teams?id=50", """
                {
                  "errors": [],
                  "response": [
                    {
                      "team": {
                        "id": 50,
                        "name": "Manchester City",
                        "national": false,
                        "founded": 1880,
                        "logo": "https://example.com/manchester-city.png"
                      }
                    }
                  ]
                }
                """);

        TeamInfo result = provider.fetchTeam(50L);

        assertEquals(new TeamInfo(
                50L,
                "Manchester City",
                "https://example.com/manchester-city.png",
                false), result);
    }

    @Test
    @DisplayName("팀 조회가 정상 빈 응답이면 유령 팀을 만들지 않고 실패시킨다")
    void rejectsEmptyTeamResponse() {
        expectJson("/teams?id=999", """
                {"errors": [], "results": 0, "response": []}
                """);

        assertThrows(IllegalStateException.class, () -> provider.fetchTeam(999L));
    }

    @Test
    @DisplayName("이적 응답 순서와 무관하게 날짜 오름차순으로 정렬한다")
    void mapsAndSortsTransfers() {
        expectJson("/transfers?player=276", """
                {
                  "errors": [],
                  "response": [
                    {
                      "transfers": [
                        {
                          "date": "2025-02-03",
                          "type": "Loan",
                          "teams": {"out": {"id": 33}, "in": {"id": 44}}
                        },
                        {
                          "date": "2023-08-12",
                          "type": "€ 95M",
                          "teams": {"out": {"id": 47}, "in": {"id": 157}}
                        }
                      ]
                    }
                  ]
                }
                """);

        List<TransferRecord> result = provider.fetchTransfers(276L);

        assertEquals(List.of(
                new TransferRecord(LocalDate.parse("2023-08-12"), 47L, 157L),
                new TransferRecord(LocalDate.parse("2025-02-03"), 33L, 44L)
        ), result);
    }

    @Test
    @DisplayName("팀·시즌 경기의 ID·날짜·대회·종료 상태를 그대로 매핑한다")
    void mapsTeamSeasonFixtures() {
        expectJson("/fixtures?team=50&season=2024", """
                {
                  "errors": [],
                  "paging": {"current": 1, "total": 1},
                  "response": [
                    {
                      "fixture": {
                        "id": 1208037,
                        "date": "2024-08-24T14:00:00+00:00",
                        "status": {"short": "FT"}
                      },
                      "league": {"id": 39}
                    },
                    {
                      "fixture": {
                        "id": 1300000,
                        "date": "2025-01-01T20:30:00+09:00",
                        "status": {"short": "AET"}
                      },
                      "league": {"id": 45}
                    }
                  ]
                }
                """);

        List<TeamSeasonFixture> result = provider.fetchTeamSeasonFixtures(50L, 2024);

        assertAll(
                () -> assertEquals(2, result.size()),
                () -> assertEquals(
                        new TeamSeasonFixture(1208037L, LocalDate.parse("2024-08-24"), 39L, "FT"),
                        result.get(0)),
                () -> assertEquals(
                        new TeamSeasonFixture(1300000L, LocalDate.parse("2025-01-01"), 45L, "AET"),
                        result.get(1))
        );
    }

    @Test
    @DisplayName("경기 응답이 여러 페이지면 분모를 조용히 잘라 쓰지 않고 실패시킨다")
    void rejectsPagedFixtureResponse() {
        expectJson("/fixtures?team=50&season=2024", """
                {
                  "errors": [],
                  "paging": {"current": 1, "total": 2},
                  "response": []
                }
                """);

        assertThrows(
                IllegalStateException.class,
                () -> provider.fetchTeamSeasonFixtures(50L, 2024)
        );
    }

    @Test
    @DisplayName("대회 seasons 배열에서 요청 연도와 같은 달력만 선택한다")
    void selectsRequestedSeasonCalendar() {
        expectJson("/leagues?season=2024", """
                {
                  "errors": [],
                  "response": [
                    {
                      "league": {"id": 39},
                      "seasons": [
                        {"year": 2023, "start": "2023-08-11", "end": "2024-05-19"},
                        {"year": 2024, "start": "2024-08-16", "end": "2025-05-25"}
                      ]
                    },
                    {
                      "league": {"id": 45},
                      "seasons": [
                        {"year": 2024, "start": "2024-08-10", "end": "2025-05-17"}
                      ]
                    }
                  ]
                }
                """);

        List<CompetitionCalendar> result = provider.fetchSeasonCalendar(2024);

        assertEquals(List.of(
                new CompetitionCalendar(39L, LocalDate.parse("2024-08-16"), LocalDate.parse("2025-05-25")),
                new CompetitionCalendar(45L, LocalDate.parse("2024-08-10"), LocalDate.parse("2025-05-17"))
        ), result);
    }

    @Test
    @DisplayName("HTTP 200 오류 봉투를 정상 빈 응답으로 취급하지 않는다")
    void rejectsApiErrorEnvelope() {
        expectJson("/teams?id=50", """
                {
                  "errors": {"rateLimit": "quota exceeded"},
                  "response": []
                }
                """);

        assertThrows(IllegalStateException.class, () -> provider.fetchTeam(50L));
    }

    @Test
    @DisplayName("응답 본문이 없으면 실패시킨다")
    void rejectsMissingBody() {
        server.expect(once(), requestTo("/transfers?player=276"))
                .andExpect(method(GET))
                .andRespond(withNoContent());

        assertThrows(IllegalStateException.class, () -> provider.fetchTransfers(276L));
    }

    private void expectJson(String uri, String body) {
        server.expect(once(), requestTo(uri))
                .andExpect(method(GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }
}
