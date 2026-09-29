package com.dfkef.footballstock.player.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.provider.ManualPlayerDataProvider;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.player.provider.ListingDataProvider;
import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import java.time.LocalDate;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class ManualListingServiceTest {

    private static final long EXTERNAL_PLAYER_ID = 306L;
    private static final long TEAM_ID = 50L;
    private static final long LEAGUE_ID = 39L;

    private final ListingService listingService = mock(ListingService.class);
    private final ManualPlayerDataProvider manualProvider = new ManualPlayerDataProvider();
    private final ManualListingService service =
            new ManualListingService(listingService, manualProvider);

    @Test
    @DisplayName("수기 입력을 두 Provider 계약으로 묶어 기존 상장 핵심 흐름에 전달한다")
    void mapsManualInputIntoTheSharedListingFlow() {
        ManualListingRequest request = manualRequest(2023, 2024);
        MockMultipartFile fixturesCsv = fixturesCsv(2023, 2024);
        when(listingService.listPlayer(
                request.listingRequest(), manualProvider, manualProvider)).thenReturn(11L);

        long playerId = service.listPlayer(request, fixturesCsv);

        assertEquals(11L, playerId);
        verify(listingService).listPlayer(
                request.listingRequest(), manualProvider, manualProvider);
        assertEquals(List.of(2023, 2024), manualProvider.fetchSeasons(EXTERNAL_PLAYER_ID));
        assertEquals(request.seasonStats().getFirst().stats(),
                manualProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023));
        assertEquals(request.teams().getFirst(), manualProvider.fetchTeam(TEAM_ID));
        assertEquals(List.of(new TeamSeasonFixture(
                        2023L, LocalDate.of(2023, 8, 1), LEAGUE_ID, "FT")),
                manualProvider.fetchTeamSeasonFixtures(TEAM_ID, 2023));
        assertEquals(request.seasonCalendars().getFirst().competitions(),
                manualProvider.fetchSeasonCalendar(2023));
        assertEquals("MANUAL", manualProvider.providerKey());
    }

    @Test
    @DisplayName("같은 시즌 입력이 중복되면 상장 핵심 흐름을 호출하기 전에 거부한다")
    void rejectsDuplicateSeasonInputsBeforeListing() {
        ManualListingRequest request = manualRequest(2023, 2023);
        MockMultipartFile fixturesCsv = fixturesCsv(2023);

        assertThrows(IllegalStateException.class, () -> service.listPlayer(request, fixturesCsv));

        verify(listingService, never()).listPlayer(
                any(ListingRequest.class),
                any(PlayerSeasonStatsProvider.class),
                any(ListingDataProvider.class));
    }

    private ManualListingRequest manualRequest(int firstSeason, int secondSeason) {
        ListingRequest listingRequest = new ListingRequest(
                EXTERNAL_PLAYER_ID,
                "Erling Haaland",
                "https://example.com/haaland.png",
                "Manchester City",
                "FW",
                50);
        SeasonCompetitionStats stats = new SeasonCompetitionStats(
                TEAM_ID, LEAGUE_ID, 30, 28, 25, 5, 7_500, 0, 2_500);

        return new ManualListingRequest(
                listingRequest,
                List.of(
                        new ManualListingRequest.SeasonStatsInput(firstSeason, List.of(stats)),
                        new ManualListingRequest.SeasonStatsInput(secondSeason, List.of(stats))),
                List.of(new TeamInfo(TEAM_ID, "Manchester City", false)),
                List.of(),
                List.of(
                        seasonCalendar(firstSeason),
                        seasonCalendar(secondSeason)));
    }

    private MockMultipartFile fixturesCsv(int... seasons) {
        StringBuilder csv = new StringBuilder(
                "teamId,seasonYear,externalFixtureId,kickoffDate,leagueId,statusShort\n");
        for (int season : seasons) {
            csv.append(TEAM_ID).append(',')
                    .append(season).append(',')
                    .append(season).append(',')
                    .append(season).append("-08-01,")
                    .append(LEAGUE_ID).append(",FT\n");
        }
        return new MockMultipartFile(
                "teamSeasonFixturesCsv",
                "team-season-fixtures.csv",
                "text/csv",
                csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private ManualListingRequest.SeasonCalendarInput seasonCalendar(int season) {
        return new ManualListingRequest.SeasonCalendarInput(
                season,
                List.of(new CompetitionCalendar(
                        LEAGUE_ID,
                        LocalDate.of(season, 7, 1),
                        LocalDate.of(season + 1, 6, 30))));
    }
}
