package com.dfkef.footballstock.player.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.market.service.MarketQueryService;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.ApiFootballPlayerStatsProvider;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogSyncResult;
import com.dfkef.footballstock.player.service.CupCatalogImporter;
import com.dfkef.footballstock.player.service.LeagueCatalogImporter;
import com.dfkef.footballstock.player.service.LeagueCatalogImporter.LeagueImportResult;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.ManualListingService;
import com.dfkef.footballstock.player.service.PlayerService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

/** {@link AdminPlayerController}의 운영 임포트 진입점 위임을 검증한다. */
class AdminPlayerControllerTest {

    private final ListingService listingService = mock(ListingService.class);
    private final ManualListingService manualListingService = mock(ManualListingService.class);
    private final ApiFootballPlayerStatsProvider playerStatsProvider =
            mock(ApiFootballPlayerStatsProvider.class);
    private final ApiFootballListingDataProvider listingDataProvider =
            mock(ApiFootballListingDataProvider.class);
    private final CompetitionRepository competitionRepository = mock(CompetitionRepository.class);
    private final LeagueCatalogImporter leagueCatalogImporter = mock(LeagueCatalogImporter.class);
    private final CupCatalogImporter cupCatalogImporter = mock(CupCatalogImporter.class);
    private final PlayerService playerService = mock(PlayerService.class);
    private final MarketQueryService marketQueryService = mock(MarketQueryService.class);
    private final AccountTransactionService accountTransactionService = mock(AccountTransactionService.class);
    private final AdminPlayerController controller = new AdminPlayerController(
            listingService,
            manualListingService,
            playerStatsProvider,
            listingDataProvider,
            competitionRepository,
            leagueCatalogImporter,
            cupCatalogImporter,
            playerService,
            marketQueryService,
            accountTransactionService
    );

    @Test
    void importsUploadedLeagueCatalog() {
        MockMultipartFile leagueCsv = new MockMultipartFile(
                "leagueCsv", "leagues.csv", "text/csv", "league".getBytes());
        LeagueImportResult expected = new LeagueImportResult(
                new CatalogSyncResult(2, 1, 0, List.of()),
                LocalDate.of(2026, 9, 1),
                3);
        when(leagueCatalogImporter.importCatalog(leagueCsv)).thenReturn(expected);

        LeagueImportResult actual = controller.importLeagues(leagueCsv);

        assertSame(expected, actual);
        verify(leagueCatalogImporter).importCatalog(leagueCsv);
    }

    @Test
    void importsUploadedCupCatalog() {
        MockMultipartFile cupCsv = new MockMultipartFile(
                "cupCsv", "cups.csv", "text/csv", "cup".getBytes());
        CatalogSyncResult expected = new CatalogSyncResult(1, 2, 3, List.of(39L));
        when(cupCatalogImporter.importCatalog(cupCsv)).thenReturn(expected);

        CatalogSyncResult actual = controller.importCups(cupCsv);

        assertSame(expected, actual);
        verify(cupCatalogImporter).importCatalog(cupCsv);
    }

    @Test
    void readsImportStatus() {
        LocalDate latestDate = LocalDate.of(2026, 9, 1);
        when(competitionRepository.count()).thenReturn(12L);
        when(leagueCatalogImporter.latestSnapshotDate()).thenReturn(latestDate);
        when(leagueCatalogImporter.countSnapshots(latestDate)).thenReturn(8L);

        var status = controller.getImportStatus();

        assertEquals(12L, status.competitionCount());
        assertEquals(latestDate, status.latestStrengthAsOfDate());
        assertEquals(8L, status.latestStrengthCount());
    }

    @Test
    void changesTradingStatus() {
        controller.changeTradingStatus(42L, "SUSPENDED");

        verify(listingService).changeTradingStatus(42L, "SUSPENDED");
    }

    @Test
    void combinesAdminPlayerMetrics() {
        PlayerResponse player = mock(PlayerResponse.class);
        when(player.id()).thenReturn(42L);
        when(playerService.getAdminPlayerInfo()).thenReturn(List.of(
                new AdminPlayerResponse.PlayerInfo(player, 276L, "HIGH")));
        when(marketQueryService.getTodayVolumes(List.of(42L))).thenReturn(Map.of(42L, 18L));
        when(accountTransactionService.getTreasuryShares(List.of(42L))).thenReturn(Map.of(42L, 7_000L));

        var players = controller.getPlayers();

        assertEquals(18L, players.getFirst().todayVolume());
        assertEquals(7_000L, players.getFirst().treasuryShares());
        assertEquals("HIGH", players.getFirst().botIntensity());
    }

    @Test
    void previewsListing() {
        var request = new com.dfkef.footballstock.player.dto.ListingRequest(
                276L, "Player", "photo", "Team", "FW", 200);

        controller.previewListing(request);

        verify(listingService).previewListing(request, playerStatsProvider, listingDataProvider);
    }

    @Test
    void listsPlayerWithUploadedFixtureCsv() {
        ManualListingRequest request = mock(ManualListingRequest.class);
        MockMultipartFile fixturesCsv = new MockMultipartFile(
                "teamSeasonFixturesCsv", "fixtures.csv", "text/csv", "fixture".getBytes());
        when(manualListingService.listPlayer(request, fixturesCsv)).thenReturn(42L);

        long playerId = controller.listPlayerByManual(request, fixturesCsv);

        assertEquals(42L, playerId);
        verify(manualListingService).listPlayer(request, fixturesCsv);
    }
}
