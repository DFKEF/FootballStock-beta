package com.dfkef.footballstock.player.provider;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withNoContent;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballRequestLimitException;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.provider.dto.ListingData.CurrentClubSnapshot;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import tools.jackson.databind.json.JsonMapper;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.service.CurrentClubSelector;
import java.time.LocalDate;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import java.util.List;
import java.util.Optional;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class ApiFootballListingDataProviderTest {

    @Test
    void resolvesOnlyUniqueSupportedCurrentLeague() {
        CurrentClubSnapshot snapshot = new CurrentClubSnapshot(LocalDate.of(2026, 7, 24),
                Map.of(39L, 3, 140L, 2));
        assertEquals(39L, provider.resolveCurrentLeagueId(50L, snapshot,
                Map.of(50L, List.of(2L, 39L, 39L))));
        org.junit.jupiter.api.Assertions.assertNull(provider.resolveCurrentLeagueId(50L, snapshot,
                Map.of(50L, List.of(39L, 140L))));
        org.junit.jupiter.api.Assertions.assertNull(provider.resolveCurrentLeagueId(50L, snapshot,
                Map.of(50L, List.of(2L))));
        org.junit.jupiter.api.Assertions.assertNull(provider.resolveCurrentLeagueId(50L, snapshot, Map.of()));
    }

    private MockRestServiceServer server;
    private ApiFootballListingDataProvider provider;
    private CompetitionClassificationRepository classificationRepository;
    private LeagueStrengthSnapshotRepository strengthRepository;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        classificationRepository = mock(CompetitionClassificationRepository.class);
        strengthRepository = mock(LeagueStrengthSnapshotRepository.class);
        LocalDate sourceAsOfDate = LocalDate.of(2026, 7, 24);
        when(strengthRepository.findLatestSourceAsOfDate("OPTA")).thenReturn(Optional.of(sourceAsOfDate));
        CompetitionClassification classification = mock(CompetitionClassification.class);
        when(classification.getApiFootballLeagueId()).thenReturn(39L);
        when(classification.getCompetitionType()).thenReturn(CompetitionType.DOMESTIC_LEAGUE);
        when(classificationRepository.findAll()).thenReturn(List.of(classification));
        LeagueStrengthSnapshot strength = mock(LeagueStrengthSnapshot.class);
        when(strength.getLeagueId()).thenReturn(39L);
        when(strength.getLeagueRank()).thenReturn(3);
        when(strengthRepository.findAllBySourceAndSourceAsOfDate("OPTA", sourceAsOfDate))
                .thenReturn(List.of(strength));
        provider = new ApiFootballListingDataProvider(client, new ApiFootballFixtureProvider(client),
                classificationRepository, strengthRepository, new CurrentClubSelector(),
                java.time.Clock.fixed(java.time.Instant.parse("2026-10-08T00:00:00Z"), java.time.ZoneOffset.UTC));
    }

    @AfterEach
    void verifyServer() {
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    @DisplayName("현재 소속 판정의 분류 또는 최신 묶음이 비어 있으면 카탈로그 미준비로 구분한다")
    void rejectsUnpreparedCurrentClubCatalog(boolean missingClassification) {
        if (missingClassification) {
            when(classificationRepository.findAll()).thenReturn(List.of());
        } else {
            when(strengthRepository.findAllBySourceAndSourceAsOfDate("OPTA", LocalDate.of(2026, 7, 24)))
                    .thenReturn(List.of());
        }

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                provider::loadCurrentClubSnapshot);

        org.junit.jupiter.api.Assertions.assertTrue(exception.getMessage().contains("catalog is not ready"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "\" Gianluigi \"|\" Donnarumma \"|Gianluigi Donnarumma",
            "null|\" Donnarumma \"|Donnarumma",
            "\" Gianluigi \"|null|Gianluigi",
            "null|null|G. Donnarumma"
    })
    @DisplayName("이름과 성을 조합하고 둘 다 없을 때만 기존 이름을 사용한다")
    void buildsPlayerNameFromFirstAndLastName(String firstname, String lastname, String expectedName) {
        expectJson("/players/seasons?player=1", """
                {"errors": [], "response": [2024, 2025]}
                """);
        expectJson("/players?id=1&season=2025", """
                {
                  "errors": [],
                  "response": [{
                    "player": {
                      "name": "G. Donnarumma",
                      "firstname": %s,
                      "lastname": %s,
                      "photo": "https://example.com/player.png"
                    },
                    "statistics": [{
                      "team": {"name": "Manchester City"},
                      "games": {"position": "Goalkeeper"}
                    }]
                  }]
                }
                """.formatted(firstname, lastname));
        expectCurrentClub(1L, 50L, "Manchester City", "Goalkeeper");

        assertEquals(expectedName, provider.fetchPlayerListingInfo(1L).name());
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
    @DisplayName("국가대표 통계가 첫 번째여도 현재 클럽을 표시한다")
    void usesCurrentClubInsteadOfFirstNationalStatistic() {
        expectJson("/players/seasons?player=425733", """
                {"errors": [], "response": [2025]}
                """);
        expectJson("/players?id=425733&season=2025", """
                {"errors": [], "response": [{
                  "player": {"name": "Estevao", "firstname": "Estevao", "lastname": null,
                             "photo": "https://example.com/player.png"},
                  "statistics": [{"team": {"id": 6, "name": "Brazil"},
                                  "games": {"position": "Attacker"}}]
                }]}
                """);
        expectJson("/players/squads?player=425733", """
                {"errors": [], "response": [
                  {"team": {"id": 6, "name": "Brazil"},
                   "players": [{"id": 425733, "name": "Estevao", "position": "Attacker"}]},
                  {"team": {"id": 49, "name": "Chelsea"},
                   "players": [{"id": 425733, "name": "Estevao", "position": "Attacker"}]}
                ]}
                """);
        expectTeam(6L, "Brazil", true);
        expectTeam(49L, "Chelsea", false);

        expectCurrentLeague(49L, 39L);

        PlayerListingInfo info = provider.fetchPlayerListingInfo(425733L);
        assertEquals("Chelsea", info.team());
        JsonMapper mapper = JsonMapper.builder().build();
        assertEquals(39L, mapper.readTree(mapper.writeValueAsString(info)).path("currentLeagueId").asLong());
    }

    @Test
    @DisplayName("국가대표 여부가 누락된 팀을 클럽으로 취급하지 않는다")
    void rejectsTeamWithoutNationalFlag() {
        expectJson("/teams?id=6", """
                {"errors": [], "response": [{"team": {"id": 6, "name": "Brazil"}}]}
                """);

        assertThrows(IllegalStateException.class, () -> provider.fetchTeam(6L));
    }

    @ParameterizedTest
    @CsvSource({"0", "2"})
    @DisplayName("현재 클럽 후보가 없거나 여러 개면 프로필 조회를 실패시킨다")
    void rejectsUnresolvedCurrentClub(int clubCount) {
        expectPlayerProfile("[]");
        String candidates = clubCount == 0 ? "[]" : """
                [{"team": {"id": 49, "name": "Chelsea"},
                  "players": [{"id": 1, "name": "Player", "position": "Attacker"}]},
                 {"team": {"id": 50, "name": "Manchester City"},
                  "players": [{"id": 1, "name": "Player", "position": "Attacker"}]}]
                """;
        expectJson("/players/squads?player=1", "{\"errors\": [], \"response\": " + candidates + "}");
        if (clubCount == 2) {
            expectTeam(49L, "Chelsea", false);
            expectTeam(50L, "Manchester City", false);
            expectCurrentLeague(49L, 39L);
            expectCurrentLeague(50L, 39L);
            expectSquad(49L, "[{\"id\":1}]");
            expectSquad(50L, "[{\"id\":1}]");
            expectJson("/transfers?player=1", "{\"errors\":[],\"response\":[]}");
        }

        assertThrows(IllegalStateException.class, () -> provider.fetchPlayerListingInfo(1L));
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    @DisplayName("누락된 포지션은 현재 클럽 통계로만 보완한다")
    void usesOnlyCurrentClubStatisticForMissingPosition(boolean hasClubStatistic) {
        String statistics = """
                [{"team": {"id": 6, "name": "Brazil"}, "games": {"position": "Goalkeeper"}}%s]
                """.formatted(hasClubStatistic
                        ? ",{\"team\": {\"id\": 49}, \"games\": {\"position\": \"Attacker\"}}" : "");
        expectPlayerProfile(statistics);
        expectCurrentClub(1L, 49L, "Chelsea", "");

        if (hasClubStatistic) {
            assertEquals("Attacker", provider.fetchPlayerListingInfo(1L).position());
        } else {
            assertThrows(IllegalStateException.class, () -> provider.fetchPlayerListingInfo(1L));
        }
    }

    @Test
    @DisplayName("소속 후보의 팀 번호를 중복 제거하고 국가대표를 제외한다")
    void filtersNationalTeamsAndDuplicateCandidates() {
        expectJson("/players/squads?player=1", """
                {"errors": [], "response": [
                  {"team": {"id": 6, "name": "Brazil"}, "players": [{"id": 1, "name": "Player"}]},
                  {"team": {"id": 49, "name": "Chelsea"}, "players": [{"id": 1, "name": "Player"}]},
                  {"team": {"id": 49, "name": "Chelsea"}, "players": [{"id": 1, "name": "Player"}]}
                ]}
                """);
        expectTeam(6L, "Brazil", true);
        expectTeam(49L, "Chelsea", false);

        assertEquals(List.of(49L), provider.fetchClubTeams(1L).stream()
                .map(TeamCandidate::externalTeamId)
                .toList());
    }

    @ParameterizedTest
    @CsvSource({"17664", "17665"})
    @DisplayName("올스타 ID 상수 없이 현재 참가 대회 필터로 정상 클럽을 선택한다")
    void excludesAllStarTeams(long allStarTeamId) {
        expectJson("/players/squads?player=154", """
                {"errors": [], "response": [
                  {"team": {"id": 9568, "name": "Inter Miami"},
                   "players": [{"id": 154, "name": "Messi", "position": "Attacker"}]},
                  {"team": {"id": %d, "name": "All-Stars"},
                   "players": [{"id": 154, "name": "Messi", "position": "Attacker"}]}
                ]}
                """.formatted(allStarTeamId));
        expectTeam(9568L, "Inter Miami", false);
        expectTeam(allStarTeamId, "All-Stars", false);
        expectCurrentLeague(9568L, 253L);
        // 17665의 866은 보존 표본의 대회 ID다. 17664의 대회는 합성 미지원 입력이다.
        expectCurrentLeague(allStarTeamId, allStarTeamId == 17665L ? 866L : 99001L);
        CurrentClubSnapshot snapshot = new CurrentClubSnapshot(LocalDate.of(2026, 7, 24), Map.of(253L, 24));

        assertEquals(9568L, provider.fetchCurrentClub(154L, snapshot, new LinkedHashMap<>()).externalTeamId());
    }

    @Test
    @DisplayName("팀 판별 조회 실패를 빈 클럽 후보로 바꾸지 않는다")
    void propagatesTeamLookupFailure() {
        expectJson("/players/squads?player=1", """
                {"errors": [], "response": [{"team": {"id": 49, "name": "Chelsea"},
                  "players": [{"id": 1, "name": "Player"}]}]}
                """);
        expectJson("/teams?id=49", "{\"errors\": [], \"response\": []}");

        assertThrows(IllegalStateException.class, () -> provider.fetchClubTeams(1L));
    }

    @Test
    @DisplayName("팀 판별 중 일일 요청 한도를 만나면 기존 동기화 중지 예외로 전달한다")
    void preservesRequestLimitFailureDuringTeamLookup() {
        expectJson("/teams?id=49", """
                {"errors": {"requests": "quota exceeded"}, "response": []}
                """);

        assertThrows(ApiFootballRequestLimitException.class, () -> provider.fetchTeam(49L));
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

        assertEquals("API_FOOTBALL", provider.providerKey());
        List<TransferRecord> result = provider.fetchTransfers(276L);
        JsonMapper mapper = JsonMapper.builder().build();
        assertEquals("Loan", mapper.readTree(mapper.writeValueAsString(result)).path(1).path("type").asString());

        assertEquals(List.of(
                new TransferRecord(LocalDate.parse("2023-08-12"), 47L, 157L, "€ 95M"),
                new TransferRecord(LocalDate.parse("2025-02-03"), 33L, 44L, "Loan")
        ), result);
    }

    @ParameterizedTest(name = "player={0}, partialFirst={4}")
    @CsvSource({
            "1622, 2025-09-01, 85, 50, true",
            "1622, 2025-09-01, 85, 50, false",
            "387521, 2025-06-01, 608, 47, true",
            "387521, 2025-06-01, 608, 47, false",
            "367636, 2025-02-04, 99, 94, true",
            "367636, 2025-02-04, 99, 94, false"
    })
    @DisplayName("돈나룸마·부슈코비치·자케의 불완전 중복을 유일한 정상 이동으로 정리한다")
    void resolvesObservedIncompleteDuplicateTransfers(long playerId, String date,
            long outTeamId, long inTeamId, boolean partialFirst) {
        // 날짜와 팀 번호는 관찰한 자료다. type은 정규화에 사용하지 않는 고정 표시값이다.
        String complete = transferJson(date, Long.toString(outTeamId), Long.toString(inTeamId), "N/A");
        String partial = transferJson(date, "null", Long.toString(inTeamId), "N/A");
        String rows = partialFirst ? partial + "," + complete : complete + "," + partial;
        expectJson("/transfers?player=" + playerId, transfersResponse(rows + "," + complete));

        assertEquals(List.of(new TransferRecord(LocalDate.parse(date), outTeamId, inTeamId, "N/A")),
                provider.fetchTransfers(playerId));
    }

    @Test
    @DisplayName("도착 팀 ID가 빠진 중복도 알려진 출발 팀과 날짜로 유일하게 대응한다")
    void resolvesIncompleteDestinationWithUniqueCompleteTransfer() {
        expectJson("/transfers?player=1", transfersResponse(
                transferJson("2025-01-01", "49", "null", "Loan") + ","
                        + transferJson("2025-01-01", "49", "50", "Loan")));

        assertEquals(List.of(new TransferRecord(LocalDate.of(2025, 1, 1), 49L, 50L, "Loan")),
                provider.fetchTransfers(1L));
    }

    @Test
    @DisplayName("같은 날짜의 완전 이동 중복만 합치고 다른 날짜의 이동은 보존한다")
    void deduplicatesCompleteTransfersWithoutMergingDifferentDates() {
        String first = transferJson("2025-08-30", "85", "50", "N/A");
        String second = transferJson("2025-09-01", "85", "50", "N/A");
        expectJson("/transfers?player=1622", transfersResponse(second + "," + first + "," + second));

        assertEquals(List.of(
                new TransferRecord(LocalDate.of(2025, 8, 30), 85L, 50L, "N/A"),
                new TransferRecord(LocalDate.of(2025, 9, 1), 85L, 50L, "N/A")),
                provider.fetchTransfers(1622L));
    }

    @Test
    @DisplayName("불완전 중복을 정리해도 서로 다른 날짜의 임대와 복귀는 남긴다")
    void preservesLoanAndReturnWhileResolvingIncompleteDuplicate() {
        expectJson("/transfers?player=1", transfersResponse(
                transferJson("2025-06-01", "50", "49", "N/A") + ","
                        + transferJson("2024-08-01", "null", "50", "Loan") + ","
                        + transferJson("2024-08-01", "49", "50", "Loan")));

        assertEquals(List.of(
                new TransferRecord(LocalDate.of(2024, 8, 1), 49L, 50L, "Loan"),
                new TransferRecord(LocalDate.of(2025, 6, 1), 50L, 49L, "N/A")),
                provider.fetchTransfers(1L));
    }

    @ParameterizedTest(name = "unresolved={0}")
    @ValueSource(strings = {"conflictingPaths", "differentDate", "differentKnownTeam", "bothMissing"})
    @DisplayName("확정할 수 없는 불완전 이동을 팀명 추측이나 다른 날짜의 이동으로 보충하지 않는다")
    void rejectsUnresolvedIncompleteTransfers(String scenario) {
        String complete = transferJson("2025-01-01", "49", "50", "Loan");
        String partial = switch (scenario) {
            case "differentDate" -> transferJson("2025-01-02", "null", "50", "Loan");
            case "differentKnownTeam" -> transferJson("2025-01-01", "null", "51", "Loan");
            case "bothMissing" -> transferJson("2025-01-01", "null", "null", "Loan");
            default -> transferJson("2025-01-01", "null", "50", "Loan") + ","
                    + transferJson("2025-01-01", "51", "50", "Loan");
        };
        expectJson("/transfers?player=1", transfersResponse(complete + "," + partial));

        assertThrows(IllegalStateException.class, () -> provider.fetchTransfers(1L));
    }

    @Test
    @DisplayName("현재 클럽 판정도 정규화한 이적을 사용해 돈나룸마의 도착 팀을 고른다")
    void currentClubSelectionUsesNormalizedObservedTransfer() {
        // 후보가 동시에 명단에 남은 상황은 합성 입력이며, 이적 행은 관찰한 날짜·팀 번호다.
        expectJson("/players/squads?player=1622", """
                {"errors": [], "response": [
                  {"team": {"id": 85, "name": "PSG"},
                   "players": [{"id": 1622, "position": "Goalkeeper"}]},
                  {"team": {"id": 50, "name": "Manchester City"},
                   "players": [{"id": 1622, "position": "Goalkeeper"}]}
                ]}
                """);
        expectTeam(85L, "PSG", false);
        expectTeam(50L, "Manchester City", false);
        expectCurrentLeague(85L, 61L);
        expectCurrentLeague(50L, 39L);
        expectSquad(85L, "[{\"id\":1622}]");
        expectSquad(50L, "[{\"id\":1622}]");
        expectJson("/transfers?player=1622", transfersResponse(
                transferJson("2025-09-01", "null", "50", "N/A") + ","
                        + transferJson("2025-09-01", "85", "50", "N/A")));
        CurrentClubSnapshot snapshot = new CurrentClubSnapshot(
                LocalDate.of(2026, 7, 24), Map.of(39L, 3, 61L, 5));

        assertEquals(50L, provider.fetchCurrentClub(1622L, snapshot,
                new LinkedHashMap<>(), new LinkedHashMap<>(), null).externalTeamId());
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

    private void expectPlayerProfile(String statistics) {
        expectJson("/players/seasons?player=1", "{\"errors\": [], \"response\": [2025]}");
        expectJson("/players?id=1&season=2025", """
                {"errors": [], "response": [{"player": {"name": "Player", "firstname": "Player",
                  "photo": "https://example.com/player.png"}, "statistics": %s}]}
                """.formatted(statistics));
    }

    @Test
    @DisplayName("1군과 U19가 함께 와도 현재 지원 정규리그에 참가하는 1군을 선택한다")
    void selectsSeniorClubByCurrentSupportedLeague() {
        // 후보 조합과 current=true 응답은 계약 검증용 입력이며 실호출 표본이 아니다.
        expectPlayerProfile("[]");
        expectJson("/players/squads?player=1", """
                {"errors": [], "response": [
                  {"team": {"id": 7909, "name": "Liverpool U19"},
                   "players": [{"id": 1, "name": "Player", "position": "Attacker"}]},
                  {"team": {"id": 40, "name": "Liverpool"},
                   "players": [{"id": 1, "name": "Player", "position": "Attacker"}]}
                ]}
                """);
        expectTeam(7909L, "Liverpool U19", false);
        expectTeam(40L, "Liverpool", false);
        expectJson("/leagues?team=7909&current=true", """
                        {"errors": [], "response": [{"league": {"id": 14, "type": "League"},
                          "seasons": [{"year": 2026, "current": true}]}]}
                        """);
        expectJson("/leagues?team=40&current=true", """
                        {"errors": [], "response": [{"league": {"id": 39, "type": "League"},
                          "seasons": [{"year": 2025, "current": false},
                                      {"year": 2026, "current": true}]}]}
                        """);

        assertEquals("Liverpool", provider.fetchPlayerListingInfo(1L).team());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"league\":{},\"seasons\":[{\"year\":2026,\"current\":true}]}|incomplete",
            "{\"league\":{\"id\":39},\"seasons\":[]}|missing",
            "{\"league\":{\"id\":39},\"seasons\":[{\"year\":2025,\"current\":false}]}|missing",
            "{\"league\":{\"id\":39},\"seasons\":[{\"year\":2026}]}|flag",
            "{\"league\":{\"id\":39},\"seasons\":[{\"current\":true}]}|year"
    })
    @DisplayName("현재 참가 대회의 필수 ID·현재 시즌 누락을 미지원으로 바꾸지 않는다")
    void rejectsIncompleteCurrentLeague(String item, String reason) {
        expectJson("/leagues?team=40&current=true", "{\"errors\": [], \"response\": [" + item + "]}");
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> provider.fetchCurrentLeagueIds(40L));
        org.junit.jupiter.api.Assertions.assertTrue(exception.getMessage().contains(reason));
    }

    @Test
    @DisplayName("현재 참가 대회가 정상 빈 목록이면 빈 ID 목록을 반환한다")
    void returnsEmptyCurrentLeagueList() {
        expectJson("/leagues?team=40&current=true", "{\"errors\": [], \"response\": []}");
        assertEquals(List.of(), provider.fetchCurrentLeagueIds(40L));
    }

    @ParameterizedTest
    @CsvSource({"rateLimit", "requests"})
    @DisplayName("현재 참가 대회의 HTTP 200 오류와 요청 한도를 실패로 전달한다")
    void propagatesCurrentLeagueEnvelopeError(String key) {
        expectJson("/leagues?team=40&current=true",
                "{\"errors\": {\"" + key + "\": \"quota exceeded\"}, \"response\": []}");
        Class<? extends RuntimeException> expectedType = "requests".equals(key)
                ? ApiFootballRequestLimitException.class : IllegalStateException.class;
        assertThrows(expectedType, () -> provider.fetchCurrentLeagueIds(40L));
    }

    @Test
    @DisplayName("한 후보의 현재 참가 대회 조회가 실패하면 다른 후보를 확정하지 않는다")
    void doesNotChooseAnotherCandidateAfterLeagueFailure() {
        // 후보 조합은 정상 후보 하나와 다른 후보의 조회 실패를 확인하는 합성 입력이다.
        expectJson("/players/squads?player=1", """
                {"errors": [], "response": [
                  {"team": {"id": 40, "name": "Liverpool"}, "players": [{"id": 1, "name": "Player"}]},
                  {"team": {"id": 7909, "name": "Liverpool U19"}, "players": [{"id": 1, "name": "Player"}]}
                ]}
                """);
        expectTeam(40L, "Liverpool", false);
        expectTeam(7909L, "Liverpool U19", false);
        expectCurrentLeague(40L, 39L);
        expectJson("/leagues?team=7909&current=true", "{\"errors\": {\"server\": \"unavailable\"}, \"response\": []}");
        Map<Long, List<Long>> leagueCache = new LinkedHashMap<>();
        assertThrows(IllegalStateException.class,
                () -> provider.fetchCurrentClub(1L, provider.loadCurrentClubSnapshot(), leagueCache));
        org.junit.jupiter.api.Assertions.assertFalse(leagueCache.containsKey(7909L));
    }

    @Test
    @DisplayName("최신 Opta 묶음과 국내 리그 분류 교집합만 고정하고 과거 행으로 메우지 않는다")
    void freezesOnlyLatestSupportedDomesticLeagues() {
        CompetitionClassification oldLeague = mock(CompetitionClassification.class);
        when(oldLeague.getApiFootballLeagueId()).thenReturn(140L);
        when(oldLeague.getCompetitionType()).thenReturn(CompetitionType.DOMESTIC_LEAGUE);
        CompetitionClassification cup = mock(CompetitionClassification.class);
        when(cup.getApiFootballLeagueId()).thenReturn(45L);
        when(cup.getCompetitionType()).thenReturn(CompetitionType.DOMESTIC_CUP_PRIMARY);
        CompetitionClassification league = mock(CompetitionClassification.class);
        when(league.getApiFootballLeagueId()).thenReturn(39L);
        when(league.getCompetitionType()).thenReturn(CompetitionType.DOMESTIC_LEAGUE);
        when(classificationRepository.findAll()).thenReturn(List.of(oldLeague, cup, league));
        CurrentClubSnapshot snapshot = provider.loadCurrentClubSnapshot();
        assertEquals(Map.of(39L, 3), snapshot.supportedLeagueRanks());
        assertThrows(UnsupportedOperationException.class, () -> snapshot.supportedLeagueRanks().put(140L, 53));
        verify(strengthRepository, times(1)).findLatestSourceAsOfDate("OPTA");
        verify(strengthRepository, never()).findBySourceAndSourceAsOfDateAndLeagueId(anyString(), any(), anyLong());
    }

    @Test
    @DisplayName("Opta 묶음이 없으면 팀을 미지원으로 처리하지 않고 카탈로그 미준비로 중단한다")
    void rejectsMissingCurrentClubCatalogBeforeApiCalls() {
        when(strengthRepository.findLatestSourceAsOfDate("OPTA")).thenReturn(Optional.empty());
        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> provider.fetchPlayerListingInfo(1L));
        org.junit.jupiter.api.Assertions.assertTrue(exception.getMessage().contains("catalog is not ready"));
    }

    @Test
    @DisplayName("같은 회차의 같은 팀 리그 응답은 재사용하고 새 회차에는 다시 조회한다")
    void reusesCurrentLeaguesOnlyWithinRound() {
        CurrentClubSnapshot snapshot = provider.loadCurrentClubSnapshot();
        Map<Long, List<Long>> leagueCache = new LinkedHashMap<>();
        expectCurrentClub(1L, 40L, "Liverpool", "Attacker");
        expectJson("/players/squads?player=2", """
                {"errors": [], "response": [{"team": {"id": 40, "name": "Liverpool"},
                  "players": [{"id": 2, "name": "Player"}]}]}
                """);
        expectTeam(40L, "Liverpool", false);
        expectCurrentClub(1L, 40L, "Liverpool", "Attacker");
        assertEquals(40L, provider.fetchCurrentClub(1L, snapshot, leagueCache).externalTeamId());
        assertEquals(40L, provider.fetchCurrentClub(2L, snapshot, leagueCache).externalTeamId());
        assertEquals(40L, provider.fetchCurrentClub(1L, provider.loadCurrentClubSnapshot(), new LinkedHashMap<>()).externalTeamId());
        verify(strengthRepository, times(2)).findLatestSourceAsOfDate("OPTA");
    }

    private void expectCurrentClub(long playerId, long teamId, String teamName, String position) {
        expectJson("/players/squads?player=" + playerId, """
                {"errors": [], "response": [{
                  "team": {"id": %d, "name": "%s"},
                  "players": [{"id": %d, "name": "Player", "position": "%s"}]
                }]}
                """.formatted(teamId, teamName, playerId, position));
        expectTeam(teamId, teamName, false);
        expectCurrentLeague(teamId, 39L);
    }

    @ParameterizedTest
    @CsvSource({"Loan", "N/A", "Free"})
    @DisplayName("서로 다른 구단은 현재 명단을 확인하고 도래한 최신 이적의 도착 팀을 선택한다")
    void selectsLatestTransferAfterCheckingCurrentSquads(String transferType) {
        expectTwoSupportedClubs();
        expectSquad(49L, "[{\"id\":1}]");
        expectSquad(50L, "[{\"id\":1}]");
        expectJson("/transfers?player=1", """
                {"errors": [], "response": [{"transfers": [
                  {"date":"2099-01-01","type":"Free","teams":{"out":{"id":50},"in":{"id":49}}},
                  {"date":"2026-01-01","type":"%s","teams":{"out":{"id":49},"in":{"id":50}}},
                  {"date":"2025-01-01","type":"Free","teams":{"out":{"id":50},"in":{"id":49}}},
                  {"date":"2026-01-01","type":"%s","teams":{"out":{"id":49},"in":{"id":50}}}
                ]}]}
                """.formatted(transferType, transferType));

        TeamCandidate selected = provider.fetchCurrentClub(1L, provider.loadCurrentClubSnapshot(),
                new LinkedHashMap<>(), new LinkedHashMap<>(), 49L);

        assertEquals(50L, selected.externalTeamId());
    }

    @Test
    @DisplayName("선수별 후보에 남은 옛 팀도 현재 팀 명단에 선수가 없으면 제외한다")
    void removesOldSquadMembershipBeforeLookingAtTransfers() {
        expectTwoSupportedClubs();
        expectSquad(49L, "[]");
        expectSquad(50L, "[{\"id\":1}]");

        assertEquals(50L, provider.fetchCurrentClub(1L, provider.loadCurrentClubSnapshot(),
                new LinkedHashMap<>()).externalTeamId());
    }

    private void expectTwoSupportedClubs() {
        expectTwoSupportedClubs(39L);
    }

    private void expectTwoSupportedClubs(long secondLeagueId) {
        expectJson("/players/squads?player=1", """
                {"errors": [], "response": [
                  {"team":{"id":49,"name":"Club A"},"players":[{"id":1,"name":"Player","position":"Attacker"}]},
                  {"team":{"id":50,"name":"Club B"},"players":[{"id":1,"name":"Player","position":"Attacker"}]}
                ]}
                """);
        expectTeam(49L, "Club A", false);
        expectTeam(50L, "Club B", false);
        expectCurrentLeague(49L, 39L);
        expectCurrentLeague(50L, secondLeagueId);
    }

    @Test
    void keepsVerifiedExistingClubOnlyWhenTransfersRemainAmbiguous() {
        expectTwoSupportedClubs();
        expectSquad(49L, "[{\"id\":1}]");
        expectSquad(50L, "[{\"id\":1}]");
        expectJson("/transfers?player=1", "{\"errors\":[],\"response\":[]}");

        assertEquals(49L, provider.fetchCurrentClub(1L, provider.loadCurrentClubSnapshot(),
                new LinkedHashMap<>(), new LinkedHashMap<>(), 49L).externalTeamId());
    }

    @Test
    void doesNotKeepExistingClubWhenItsRosterQueryFails() {
        expectTwoSupportedClubs();
        expectJson("/players/squads?team=49", "{\"errors\":{\"server\":\"unavailable\"},\"response\":[]}");

        assertThrows(IllegalStateException.class, () -> provider.fetchCurrentClub(
                1L, provider.loadCurrentClubSnapshot(), new LinkedHashMap<>(), new LinkedHashMap<>(), 49L));
    }

    @Test
    void rejectsMissingTransferTeamIdInsteadOfTreatingItAsZero() {
        expectJson("/transfers?player=1", """
                {"errors":[],"response":[{"transfers":[
                  {"date":"2026-01-01","teams":{"out":{},"in":{"id":50}}}
                ]}]}
                """);

        assertThrows(IllegalStateException.class, () -> provider.fetchTransfers(1L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"stringTeam", "wrongTeam", "missingPlayers", "invalidPlayer", "multiple", "missingResponse"})
    void rejectsIncompleteCurrentSquad(String variant) {
        expectTwoSupportedClubs();
        String valid = "{\"team\":{\"id\":49},\"players\":[{\"id\":1}]}";
        String response = switch (variant) {
            case "stringTeam" -> "[{\"team\":{\"id\":\"49\"},\"players\":[{\"id\":1}]}]";
            case "wrongTeam" -> "[{\"team\":{\"id\":50},\"players\":[{\"id\":1}]}]";
            case "missingPlayers" -> "[{\"team\":{\"id\":49}}]";
            case "invalidPlayer" -> "[{\"team\":{\"id\":49},\"players\":[{\"id\":0}]}]";
            case "multiple" -> "[" + valid + "," + valid + "]";
            default -> "null";
        };
        expectJson("/players/squads?team=49", "{\"errors\":[],\"response\":" + response + "}");
        assertThrows(IllegalStateException.class, () -> provider.fetchCurrentClub(
                1L, provider.loadCurrentClubSnapshot(), new LinkedHashMap<>(), new LinkedHashMap<>(), 49L));
    }

    @Test
    void rejectsHttpFailureInsteadOfReturningEmptyTeam() {
        server.expect(requestTo("/teams?id=50")).andExpect(method(GET)).andRespond(withServerError());
        assertThrows(IllegalStateException.class, () -> provider.fetchTeam(50L));
    }

    @Test
    void returnsValidatedCandidatesWhenTransfersCannotResolveClub() {
        expectTwoSupportedClubs();
        expectSquad(49L, "[{\"id\":1}]");
        expectSquad(50L, "[{\"id\":1}]");
        expectJson("/transfers?player=1", "{\"errors\":[],\"response\":[]}");

        AdminPlayerResponse.CurrentClubCandidates result =
                provider.fetchCurrentClubCandidates(1L);

        assertEquals(1L, result.externalPlayerId());
        org.junit.jupiter.api.Assertions.assertNull(result.selectedTeamId());
        org.junit.jupiter.api.Assertions.assertTrue(result.requiresSelection());
        assertEquals(List.of(49L, 50L), result.candidates().stream()
                .map(candidate -> candidate.externalTeamId()).toList());
        assertEquals(List.of(39L), result.candidates().getFirst().supportedLeagueIds());
        assertEquals(List.of(), result.transfers());
    }

    @Test
    void acceptsAdministratorSelectionOnlyAfterRecheckingCurrentCandidates() {
        expectPlayerProfile("[]");
        expectTwoSupportedClubs();
        expectSquad(49L, "[{\"id\":1}]");
        expectSquad(50L, "[{\"id\":1}]");
        expectJson("/transfers?player=1", "{\"errors\":[],\"response\":[]}");

        assertEquals(50L, provider.fetchPlayerListingInfo(1L, 50L).externalTeamId());
    }

    @ParameterizedTest
    @CsvSource({"6", "999", "0"})
    void rejectsAdministratorSelectionOutsideVerifiedCandidates(long selectedTeamId) {
        expectPlayerProfile("[]");
        expectCurrentClub(1L, 49L, "Club A", "Attacker");

        BusinessException exception = assertThrows(
                BusinessException.class,
                () -> provider.fetchPlayerListingInfo(1L, selectedTeamId));
        assertEquals(ErrorCode.INVALID_CURRENT_CLUB, exception.getErrorCode());
    }

    @ParameterizedTest
    @CsvSource({"true", "false"})
    void usesOptaWithoutCallingTransfersForConfirmedClub(boolean equalRanks) {
        // 구단 관계는 합성 입력으로만 공급한다. 운영 Map에 실존 ID를 추측해 등록하지 않는다.
        Map<Long, Set<Long>> confirmedGroups = Map.of(49L, Set.of(49L, 50L));
        CurrentClubSelector selector = new CurrentClubSelector() {
            @Override
            public boolean requiresTransferCheck(List<TeamCandidate> candidates, Map<Long, Set<Long>> groups) {
                return super.requiresTransferCheck(candidates, confirmedGroups);
            }

            @Override
            public TeamCandidate selectConfirmedClub(List<TeamCandidate> candidates,
                    Map<Long, List<Long>> leagues, Map<Long, Integer> ranks, Map<Long, Set<Long>> groups) {
                return super.selectConfirmedClub(candidates, leagues, ranks, confirmedGroups);
            }
        };
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        RestClient client = builder.build();
        ApiFootballListingDataProvider confirmedClubProvider = new ApiFootballListingDataProvider(
                client, new ApiFootballFixtureProvider(client), classificationRepository, strengthRepository,
                selector, Clock.fixed(Instant.parse("2026-10-08T00:00:00Z"), ZoneOffset.UTC));
        expectTwoSupportedClubs(equalRanks ? 39L : 140L);
        expectSquad(49L, "[{\"id\":1}]");
        expectSquad(50L, "[{\"id\":1}]");
        CurrentClubSnapshot snapshot = new CurrentClubSnapshot(
                LocalDate.of(2026, 7, 24), Map.of(39L, 3, 140L, 53));
        Map<Long, List<Long>> leagueCache = new LinkedHashMap<>();
        // 동일 리그 동률인 경우에도 이적 API로 우회하지 않는다.
        if (equalRanks) {
            assertThrows(IllegalStateException.class, () -> confirmedClubProvider.fetchCurrentClub(
                    1L, snapshot, leagueCache));
        } else {
            assertEquals(49L, confirmedClubProvider.fetchCurrentClub(1L, snapshot, leagueCache).externalTeamId());
        }
        server.verify();
    }

    @Test
    void preservesMissingRankAsUnresolvedComparisonInput() {
        CurrentClubSnapshot snapshot = provider.loadCurrentClubSnapshot();
        Map<Long, Integer> ranks = new LinkedHashMap<>(snapshot.supportedLeagueRanks());
        ranks.put(140L, null);

        CurrentClubSnapshot incompleteRanks = new CurrentClubSnapshot(snapshot.sourceAsOfDate(), ranks);

        org.junit.jupiter.api.Assertions.assertTrue(incompleteRanks.supportedLeagueRanks().containsKey(140L));
        org.junit.jupiter.api.Assertions.assertNull(incompleteRanks.supportedLeagueRanks().get(140L));
        assertThrows(UnsupportedOperationException.class, () -> incompleteRanks.supportedLeagueRanks().put(39L, 1));
    }

    @Test
    void reusesSquadOnlyWithinRoundAndRechecksOnNextRound() {
        expectTwoSupportedClubs();
        expectSquad(49L, "[{\"id\":1},{\"id\":2}]");
        expectSquad(50L, "[{\"id\":1},{\"id\":2}]");
        expectJson("/transfers?player=1", "{\"errors\":[],\"response\":[]}");
        expectJson("/players/squads?player=2", """
                {"errors":[],"response":[
                  {"team":{"id":49,"name":"Club A"},"players":[{"id":2,"name":"Player"}]},
                  {"team":{"id":50,"name":"Club B"},"players":[{"id":2,"name":"Player"}]}
                ]}
                """);
        expectTeam(49L, "Club A", false);
        expectTeam(50L, "Club B", false);
        expectJson("/transfers?player=2", "{\"errors\":[],\"response\":[]}");
        // 새 회차에는 리그·명단을 모두 다시 조회한다.
        expectTwoSupportedClubs();
        expectSquad(49L, "[{\"id\":1}]");
        expectSquad(50L, "[{\"id\":1}]");
        expectJson("/transfers?player=1", "{\"errors\":[],\"response\":[]}");
        CurrentClubSnapshot snapshot = provider.loadCurrentClubSnapshot();
        Map<Long, List<Long>> leagues = new LinkedHashMap<>();
        Map<Long, Set<Long>> squads = new LinkedHashMap<>();

        assertEquals(49L, provider.fetchCurrentClub(1L, snapshot, leagues, squads, 49L).externalTeamId());
        assertEquals(50L, provider.fetchCurrentClub(2L, snapshot, leagues, squads, 50L).externalTeamId());
        assertEquals(49L, provider.fetchCurrentClub(1L, snapshot,
                new LinkedHashMap<>(), new LinkedHashMap<>(), 49L).externalTeamId());
    }

    @Test
    void administratorSelectionDoesNotBypassTransferQueryError() {
        expectPlayerProfile("[]");
        expectTwoSupportedClubs();
        expectSquad(49L, "[{\"id\":1}]");
        expectSquad(50L, "[{\"id\":1}]");
        expectJson("/transfers?player=1", "{\"errors\":{\"server\":\"unavailable\"},\"response\":[]}");

        assertThrows(IllegalStateException.class, () -> provider.fetchPlayerListingInfo(1L, 50L));
    }

    private void expectSquad(long teamId, String players) {
        expectJson("/players/squads?team=" + teamId,
                "{\"errors\":[],\"response\":[{\"team\":{\"id\":" + teamId
                        + "},\"players\":" + players + "}]}");
    }

    private void expectCurrentLeague(long teamId, long leagueId) {
        expectJson("/leagues?team=" + teamId + "&current=true", """
                {"errors": [], "response": [{"league": {"id": %d},
                  "seasons": [{"year": 2026, "current": true}]}]}
                """.formatted(leagueId));
    }

    private void expectTeam(long teamId, String name, boolean national) {
        expectJson("/teams?id=" + teamId, """
                {"errors": [], "response": [{
                  "team": {"id": %d, "name": "%s", "national": %s}
                }]}
                """.formatted(teamId, name, national));
    }

    private void expectJson(String uri, String body) {
        server.expect(once(), requestTo(uri))
                .andExpect(method(GET))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private String transferJson(String date, String outTeamId, String inTeamId, String type) {
        return """
                {"date": "%s", "type": "%s",
                 "teams": {"out": {"id": %s}, "in": {"id": %s}}}
                """.formatted(date, type, outTeamId, inTeamId);
    }

    private String transfersResponse(String transfers) {
        return "{\"errors\": [], \"response\": [{\"transfers\": [" + transfers + "]}]}";
    }
    @Nested
    class CurrentClubSelectionRules {

        @Test
        @DisplayName("합성한 같은 구단 후보끼리만 Opta 순위가 가장 작은 팀을 선택한다")
        void selectsBestRankOnlyWithinConfirmedClub() {
            TeamCandidate senior = new TeamCandidate(90001L, "Club A", "Player", "Attacker", "a.png");
            TeamCandidate reserve = new TeamCandidate(90002L, "Club B", "Player", "Midfielder", "b.png");
            CurrentClubSelector selector = new CurrentClubSelector();
            Map<Long, List<Long>> leagues = Map.of(90001L, List.of(39L), 90002L, List.of(140L));
            Map<Long, Integer> ranks = Map.of(39L, 3, 140L, 53);

            assertEquals(senior, selector.select(List.of(reserve, senior), leagues, ranks,
                    Map.of(90001L, Set.of(90001L, 90002L))));
            org.junit.jupiter.api.Assertions.assertFalse(selector.requiresTransferCheck(
                    List.of(reserve, senior), Map.of(90001L, Set.of(90001L, 90002L))));
            assertThrows(IllegalStateException.class,
                    () -> selector.select(List.of(reserve, senior), leagues, ranks, Map.of()));
        }

        @Test
        @DisplayName("같은 구단 후보의 복수 지원 리그 중 가장 작은 순위로 비교한다")
        void usesMinimumRankAcrossCurrentSupportedLeagues() {
            TeamCandidate first = new TeamCandidate(90001L, "A", "Player", "Attacker", null);
            TeamCandidate second = new TeamCandidate(90002L, "B", "Player", "Attacker", null);
            assertEquals(first, new CurrentClubSelector().select(List.of(first, second),
                    Map.of(90001L, List.of(39L, 140L), 90002L, List.of(78L)),
                    Map.of(39L, 53, 140L, 24, 78L, 30), Map.of(90001L, Set.of(90001L, 90002L))));
        }

        @ParameterizedTest
        @CsvSource({"3", "0", "-1", "null"})
        @DisplayName("동률·0·음수·누락 순위로 같은 구단 후보를 임의 선택하지 않는다")
        void rejectsUnusableComparisonRank(String secondRank) {
            TeamCandidate first = new TeamCandidate(90001L, "A", "Player", "Attacker", null);
            TeamCandidate second = new TeamCandidate(90002L, "B", "Player", "Attacker", null);
            Map<Long, Integer> ranks = new LinkedHashMap<>();
            ranks.put(39L, 3);
            ranks.put(140L, "null".equals(secondRank) ? null : Integer.valueOf(secondRank));
            assertThrows(IllegalStateException.class, () -> new CurrentClubSelector().select(List.of(first, second),
                    Map.of(90001L, List.of(39L), 90002L, List.of(140L)), ranks,
                    Map.of(90001L, Set.of(90001L, 90002L))));
            org.junit.jupiter.api.Assertions.assertFalse(new CurrentClubSelector().requiresTransferCheck(
                    List.of(first, second), Map.of(90001L, Set.of(90001L, 90002L))));
        }

        @Test
        @DisplayName("같은 구단 A·B와 다른 구단 C가 함께 남으면 전체를 보류한다")
        void doesNotCompareUnrelatedClubAfterChoosingGroupWinner() {
            List<TeamCandidate> candidates = List.of(
                    new TeamCandidate(90001L, "A", "Player", "Attacker", null),
                    new TeamCandidate(90002L, "B", "Player", "Attacker", null),
                    new TeamCandidate(90003L, "C", "Player", "Attacker", null));
            assertThrows(IllegalStateException.class, () -> new CurrentClubSelector().select(candidates,
                    Map.of(90001L, List.of(39L), 90002L, List.of(140L), 90003L, List.of(78L)),
                    Map.of(39L, 3, 140L, 53, 78L, 24), Map.of(90001L, Set.of(90001L, 90002L))));
            org.junit.jupiter.api.Assertions.assertTrue(new CurrentClubSelector().requiresTransferCheck(
                    candidates, Map.of(90001L, Set.of(90001L, 90002L))));
        }

        @Test
        @DisplayName("유스만 남으면 보류하고 지원 B팀 단독이면 후보 밖의 부모 팀을 만들지 않는다")
        void selectsOnlyExistingSupportedCandidate() {
            TeamCandidate reserve = new TeamCandidate(90002L, "B", "Player", "Attacker", null);
            CurrentClubSelector selector = new CurrentClubSelector();
            Map<Long, Set<Long>> groups = Map.of(90001L, Set.of(90001L, 90002L));
            assertThrows(IllegalStateException.class, () -> selector.select(List.of(reserve),
                    Map.of(90002L, List.of(14L)), Map.of(39L, 3), groups));
            assertEquals(reserve, selector.select(List.of(reserve),
                    Map.of(90002L, List.of(39L)), Map.of(39L, 3), groups));
        }

        @Test
        @DisplayName("올스타 팀 번호를 모르더라도 참가 대회가 미지원이면 제외한다")
        void excludesAllStarsByLeagueInsteadOfTeamId() {
            TeamCandidate club = new TeamCandidate(9568L, "Inter Miami", "Player", "Attacker", null);
            TeamCandidate allStars = new TeamCandidate(17665L, "All-Stars", "Player", "Attacker", null);
            assertEquals(club, new CurrentClubSelector().select(List.of(allStars, club),
                    Map.of(9568L, List.of(253L), 17665L, List.of(866L)), Map.of(253L, 24), Map.of()));
        }

        @ParameterizedTest
        @CsvSource({"future", "conflict", "outside", "zero", "sameTeam"})
        void doesNotUseOlderTransfersWhenLatestMovementIsNotClear(String scenario) {
            CurrentClubSelector selector = new CurrentClubSelector();
            List<TeamCandidate> candidates = List.of(
                    new TeamCandidate(49L, "A", "Player", "Attacker", null),
                    new TeamCandidate(50L, "B", "Player", "Attacker", null));
            LocalDate today = LocalDate.of(2026, 10, 8);
            LocalDate latest = LocalDate.of(2026, 10, 1);
            List<TransferRecord> transfers = new java.util.ArrayList<>();
            if (!"future".equals(scenario)) {
                transfers.add(new TransferRecord(LocalDate.of(2025, 1, 1), 49L, 50L));
            }
            switch (scenario) {
                case "future" -> transfers.add(new TransferRecord(today.plusDays(1), 49L, 50L));
                case "conflict" -> {
                    transfers.add(new TransferRecord(latest, 49L, 50L));
                    transfers.add(new TransferRecord(latest, 50L, 49L));
                }
                case "outside" -> transfers.add(new TransferRecord(latest, 50L, 999L));
                case "zero" -> transfers.add(new TransferRecord(latest, 0L, 50L));
                case "sameTeam" -> transfers.add(new TransferRecord(latest, 50L, 50L));
                default -> throw new IllegalArgumentException(scenario);
            }

            org.junit.jupiter.api.Assertions.assertNull(selector.selectByTransfers(candidates, transfers, today));
        }

        @Test
        void followsRecordedLoanReturnWithoutInferringReturnFromType() {
            TeamCandidate first = new TeamCandidate(49L, "A", "Player", "Attacker", null);
            TeamCandidate second = new TeamCandidate(50L, "B", "Player", "Attacker", null);
            List<TransferRecord> transfers = List.of(
                    new TransferRecord(LocalDate.of(2026, 1, 1), 49L, 50L, "Loan"),
                    new TransferRecord(LocalDate.of(2026, 7, 1), 50L, 49L, "N/A"),
                    new TransferRecord(LocalDate.of(2026, 7, 1), 50L, 49L, null));

            assertEquals(first, new CurrentClubSelector().selectByTransfers(
                    List.of(second, first), transfers, LocalDate.of(2026, 10, 8)));
        }
    }
}
