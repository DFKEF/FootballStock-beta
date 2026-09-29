package com.dfkef.footballstock.player.service;

import static com.dfkef.footballstock.economy.domain.AccountType.SHARE_ISSUER;
import static com.dfkef.footballstock.economy.domain.AccountType.TREASURY;
import static com.dfkef.footballstock.economy.domain.AccountType.USER;
import static com.dfkef.footballstock.economy.domain.TransactionReason.SHARE_ISSUE;
import static com.dfkef.footballstock.player.domain.CompetitionType.DOMESTIC_CUP_PRIMARY;
import static com.dfkef.footballstock.player.domain.CompetitionType.DOMESTIC_LEAGUE;
import static com.dfkef.footballstock.player.domain.CompetitionType.EXCLUDED_FROM_ES0;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.bot.service.BotProvisioningService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.Es0SeasonInputSnapshot;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.provider.ListingDataProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.Es0SeasonInputSnapshotRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;

/**
 * 현재 자동 상장 조립 계약 테스트.
 * <p>
 * 기준 문서: {@code PLAYER-EXCHANGE-DESIGN.md} D3·D11·D26·D41·D44·D46,
 * {@code FORMULAS.md} §1·§2, {@code System Structure.md} §5.2,
 * {@code SCENARIOS.md} S1.
 */
@ExtendWith(OutputCaptureExtension.class)
class ListingServiceTest {

    private static final long EXTERNAL_PLAYER_ID = 276L;
    private static final long PLAYER_ID = 42L;
    private static final long CLUB_TEAM_ID = 50L;
    private static final long DOMESTIC_LEAGUE_ID = 39L;
    private static final LocalDate STRENGTH_DATE = LocalDate.of(2026, 7, 24);
    private static final Instant NOW = Instant.parse("2026-07-29T09:00:00Z");

    private PlayerRepository playerRepository;
    private OrderService orderService;
    private TeamRepository teamRepository;
    private CompetitionClassificationRepository classificationRepository;
    private LeagueStrengthSnapshotRepository strengthRepository;
    private Es0SeasonInputSnapshotRepository seasonInputRepository;
    private MarketConfigService marketConfigService;
    private AccountTransactionService accountTransactionService;
    private BotProvisioningService botProvisioningService;
    private PlayerSeasonStatsProvider seasonStatsProvider;
    private ListingDataProvider listingDataProvider;
    private Player persistedPlayer;
    private ListingService service;

    @BeforeEach
    void setUp() {
        playerRepository = mock(PlayerRepository.class);
        orderService = mock(OrderService.class);
        teamRepository = mock(TeamRepository.class);
        classificationRepository = mock(CompetitionClassificationRepository.class);
        strengthRepository = mock(LeagueStrengthSnapshotRepository.class);
        seasonInputRepository = mock(Es0SeasonInputSnapshotRepository.class);
        marketConfigService = mock(MarketConfigService.class);
        accountTransactionService = mock(AccountTransactionService.class);
        botProvisioningService = mock(BotProvisioningService.class);
        seasonStatsProvider = mock(PlayerSeasonStatsProvider.class);
        listingDataProvider = mock(ListingDataProvider.class);
        persistedPlayer = mock(Player.class);

        when(persistedPlayer.getId()).thenReturn(PLAYER_ID);
        when(playerRepository.save(any(Player.class))).thenReturn(persistedPlayer);

        service = new ListingService(
                playerRepository,
                orderService,
                teamRepository,
                classificationRepository,
                strengthRepository,
                seasonInputRepository,
                marketConfigService,
                accountTransactionService,
                botProvisioningService,
                new StatScoreCalculator(),
                new HistoricalScoreNormalizer(),
                new Es0Calculator(),
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Nested
    @DisplayName("현재 구현된 자동 상장")
    class AutomaticListing {

        @Test
        @DisplayName("상장이 성공하면 각 progress의 완료 결과를 순서대로 로그에 남긴다")
        void logsCompletedListingProgress(CapturedOutput output) {
            givenStandardListing(2023, 2024);

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertAll(
                    () -> assertTrue(output.getOut().contains("progress=DUPLICATE_CHECK")),
                    () -> assertTrue(output.getOut().contains("progress=SEASON_SELECTION")),
                    () -> assertTrue(output.getOut().contains("progress=SEASON_STATS_FETCH")),
                    () -> assertTrue(output.getOut().contains("progress=STRENGTH_SNAPSHOT")),
                    () -> assertTrue(output.getOut().contains("progress=SEASON_SCORE_CALCULATION")),
                    () -> assertTrue(output.getOut().contains("progress=LISTING_VALUE_CALCULATION")),
                    () -> assertTrue(output.getOut().contains("progress=PLAYER_SAVE")),
                    () -> assertTrue(output.getOut().contains("progress=SHARE_ISSUE")),
                    () -> assertTrue(output.getOut().contains("progress=BOT_PROVISIONING")),
                    () -> assertTrue(output.getOut().contains("progress=SEASON_INPUT_SAVE")),
                    () -> assertTrue(output.getOut().contains("progress=LISTING_COMPLETED")),
                    () -> assertTrue(output.getOut().contains("status=COMPLETED"))
            );
        }

        @Test
        @DisplayName("상장이 실패하면 실패한 progress와 원인 및 예외 스택을 로그에 남긴다")
        void logsFailedListingProgressAndCause(CapturedOutput output) {
            when(seasonStatsProvider.fetchSeasons(EXTERNAL_PLAYER_ID))
                    .thenThrow(new IllegalStateException("provider unavailable"));

            assertThrows(
                    IllegalStateException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertAll(
                    () -> assertTrue(output.getOut().contains("Player listing failed.")),
                    () -> assertTrue(output.getOut().contains("progress=SEASON_SELECTION")),
                    () -> assertTrue(output.getOut().contains("reason=provider unavailable")),
                    () -> assertTrue(output.getOut().contains("java.lang.IllegalStateException: provider unavailable"))
            );
        }

        @Test
        @DisplayName("이미 상장된 외부 선수 ID면 외부 조회와 저장·거래 기록·봇 생성을 하지 않고 중복 상장을 거부한다")
        void rejectsDuplicateListingBeforeAnySideEffect() {
            when(playerRepository.existsByExternalPlayerId(EXTERNAL_PLAYER_ID)).thenReturn(true);

            BusinessException exception = assertThrows(
                    BusinessException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertEquals(ErrorCode.DUPLICATE_LISTING, exception.getErrorCode());
            assertEquals(HttpStatus.CONFLICT, ErrorCode.DUPLICATE_LISTING.getStatus());
            verifyNoInteractions(seasonStatsProvider, listingDataProvider);
            verify(playerRepository, never()).save(any(Player.class));
            verify(accountTransactionService, never()).record(any(), any());
            verify(botProvisioningService, never()).provision(any(Player.class), any());
        }

        @Test
        @DisplayName("선수 저장과 주식 발행 기록 뒤 저장된 선수로 봇 초기 자산을 배정한다")
        void provisionsBotsWithTheSavedPlayer() {
            givenStandardListing(2023, 2024);

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            InOrder inOrder = inOrder(accountTransactionService, botProvisioningService);
            inOrder.verify(accountTransactionService).record(
                    isNull(),
                    argThat(lines -> lines.size() == 2
                            && lines.stream().allMatch(line -> line.reason() == SHARE_ISSUE))
            );
            inOrder.verify(botProvisioningService).provision(eq(persistedPlayer), any());
        }

        @Test
        @DisplayName("두 시즌 통계로 E[S]₀와 D를 계산해 Player에 동결하고 저장된 ID를 반환한다")
        void freezesCalculatedListingValuesAndReturnsId() {
            givenStandardListing(2023, 2024);

            long result = service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            Player saved = capturedPlayer();
            assertAll(
                    () -> assertEquals(PLAYER_ID, result),
                    () -> assertEquals(EXTERNAL_PLAYER_ID, saved.getExternalPlayerId()),
                    () -> assertEquals("Erling Haaland", saved.getName()),
                    () -> assertEquals("Manchester City", saved.getTeam()),
                    () -> assertEquals("FW", saved.getPosition()),
                    () -> assertEquals(200, saved.getMarketValueEurM()),
                    () -> assertEquals(20_000L, saved.getListingPrice()),
                    () -> assertEquals(10_000L, saved.getTotalShares()),
                    () -> assertEquals(10_000L, saved.getEs0BaselineMilli()),
                    () -> assertEquals(4_000L, saved.getDividendUnit()),
                    () -> assertEquals(BotIntensity.HIGH, saved.getBotIntensity()),
                    () -> assertEquals(PlayerStatus.LISTED, saved.getStatus()),
                    () -> assertEquals(NOW, saved.getListedAt())
            );
            verify(marketConfigService).getLong("total_shares_value");
        }

        @Test
        @DisplayName("7월 컷오프 이하에서 실제로 뛴 최신 두 시즌을 고른다")
        void selectsLatestTwoEligiblePlayedSeasons() {
            givenStandardListing(2023, 2025);
            when(seasonStatsProvider.fetchSeasons(EXTERNAL_PLAYER_ID))
                    .thenReturn(List.of(2026, 2022, 2025, 2023));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            verify(seasonStatsProvider).fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023);
            verify(seasonStatsProvider).fetchSeasonStats(EXTERNAL_PLAYER_ID, 2025);
            verify(seasonStatsProvider, never()).fetchSeasonStats(EXTERNAL_PLAYER_ID, 2022);
            verify(seasonStatsProvider, never()).fetchSeasonStats(EXTERNAL_PLAYER_ID, 2026);
        }

        @Test
        @DisplayName("컷오프 이하 시즌이 두 개보다 적으면 상장을 거부한다")
        void rejectsPlayerWithoutTwoEligibleSeasons() {
            when(seasonStatsProvider.fetchSeasons(EXTERNAL_PLAYER_ID))
                    .thenReturn(List.of(2025, 2026));

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertTrue(exception.getMessage().contains("does not have two seasons"));
            verify(playerRepository, never()).save(any(Player.class));
        }

        @Test
        @DisplayName("SHARE_ISSUER에서 TREASURY로 전량 발행을 한 그룹으로 기록한다")
        void recordsFullShareIssue() {
            givenStandardListing(2023, 2024);

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            ArgumentCaptor<List<EntryLine>> linesCaptor = entryLinesCaptor();
            verify(accountTransactionService).record(isNull(), linesCaptor.capture());
            List<EntryLine> lines = linesCaptor.getValue();

            assertEquals(2, lines.size());
            assertEntry(lines.get(0), SHARE_ISSUE, SHARE_ISSUER, 0L, -10_000L);
            assertEntry(lines.get(1), SHARE_ISSUE, TREASURY, 0L, 10_000L);
            assertSame(persistedPlayer, lines.get(0).player());
            assertSame(persistedPlayer, lines.get(1).player());
        }

        @Test
        @DisplayName("두 시즌의 분자·분모와 데이터 출처를 산정 입력 영수증으로 저장한다")
        void savesTwoSeasonInputSnapshots() {
            givenStandardListing(2023, 2024);

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            Map<Integer, Es0SeasonInputSnapshot> snapshots = capturedSeasonInputs().stream()
                    .collect(Collectors.toMap(Es0SeasonInputSnapshot::getSeasonYear, Function.identity()));

            assertEquals(2, snapshots.size());
            assertSeasonInput(snapshots.get(2023), 2023);
            assertSeasonInput(snapshots.get(2024), 2024);
        }

        @Test
        @DisplayName("리그 강도는 OPTA 최신 묶음을 한 번 고른 뒤 그 묶음 안에서 조회한다")
        void fixesOneLatestOptaVintageForTheListing() {
            givenStandardListing(2023, 2024);

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            verify(strengthRepository, times(1)).findLatestSourceAsOfDate("OPTA");
            verify(strengthRepository, times(2))
                    .findBySourceAndSourceAsOfDateAndLeagueId(
                            "OPTA", STRENGTH_DATE, DOMESTIC_LEAGUE_ID);
        }

        @Test
        @DisplayName("국내 컵은 컵 leagueId가 아니라 같은 팀의 국내 리그 강도를 사용한다")
        void domesticCupUsesTheTeamsDomesticLeagueStrength() {
            givenStandardListing(2023, 2024);
            givenClassification(45L, DOMESTIC_CUP_PRIMARY);
            when(marketConfigService.getLong(DOMESTIC_CUP_PRIMARY.name())).thenReturn(900L);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023))
                    .thenReturn(List.of(tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID),
                            oneGoalStat(CLUB_TEAM_ID, 45L)));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID),
                            oneGoalStat(CLUB_TEAM_ID, 45L)));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            verify(strengthRepository, never())
                    .findBySourceAndSourceAsOfDateAndLeagueId("OPTA", STRENGTH_DATE, 45L);
            verify(strengthRepository, atLeastOnce())
                    .findBySourceAndSourceAsOfDateAndLeagueId(
                            "OPTA", STRENGTH_DATE, DOMESTIC_LEAGUE_ID);
        }

        @ParameterizedTest
        @EnumSource(
                value = CompetitionType.class,
                names = {
                        "UEFA_CHAMPIONS_LEAGUE",
                        "UEFA_EUROPA_LEAGUE",
                        "UEFA_CONFERENCE_LEAGUE",
                        "CONMEBOL_LIBERTADORES",
                        "AFC_CHAMPIONS_LEAGUE",
                        "CAF_CHAMPIONS_LEAGUE",
                        "CONCACAF_CHAMPIONS_CUP",
                        "OFC_CHAMPIONS_LEAGUE"
                }
        )
        @DisplayName("대륙 클럽대항전은 리그 강도 행을 조회하지 않고 대회 factor만 사용한다")
        void continentalCompetitionUsesOnlyItsFactor(CompetitionType competitionType) {
            givenStandardListing(2023, 2024);
            givenClassification(2L, competitionType);
            when(marketConfigService.getLong(competitionType.name())).thenReturn(1_100L);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023))
                    .thenReturn(List.of(scorelessStat(CLUB_TEAM_ID, 2L)));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(scorelessStat(CLUB_TEAM_ID, 2L)));
            when(listingDataProvider.fetchSeasonCalendar(2023))
                    .thenReturn(List.of(calendar(2023, 2L)));
            when(listingDataProvider.fetchSeasonCalendar(2024))
                    .thenReturn(List.of(calendar(2024, 2L)));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2023))
                    .thenReturn(finishedFixtures(2023, 38, 2L));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024))
                    .thenReturn(finishedFixtures(2024, 38, 2L));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            verify(strengthRepository, never())
                    .findBySourceAndSourceAsOfDateAndLeagueId(anyString(), any(LocalDate.class), anyLong());
        }
    }

    @Nested
    @DisplayName("상장 데이터 필터와 실패 정책")
    class FilteringAndFailurePolicy {

        @Test
        @DisplayName("국가대표와 제외 대회를 먼저 거른 뒤 포함 대회에서만 평점을 검사한다")
        void filtersNationalAndExcludedStatsBeforeRatingValidation() {
            givenStandardListing(2023, 2024);
            Team nationalTeam = team(true);
            when(teamRepository.findById(10L)).thenReturn(Optional.of(nationalTeam));
            givenClassification(667L, EXCLUDED_FROM_ES0);

            SeasonCompetitionStats nationalWithoutRating =
                    new SeasonCompetitionStats(10L, 1L, 3, 1, 0, 0, null, 0, 120);
            SeasonCompetitionStats friendlyWithoutRating =
                    new SeasonCompetitionStats(CLUB_TEAM_ID, 667L, 3, 1, 0, 0, null, 0, 120);

            for (int season : List.of(2023, 2024)) {
                when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season))
                        .thenReturn(List.of(
                                tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID),
                                nationalWithoutRating,
                                friendlyWithoutRating));

                List<TeamSeasonFixture> fixtures = new ArrayList<>(
                        finishedFixtures(season, 38, DOMESTIC_LEAGUE_ID));
                fixtures.add(new TeamSeasonFixture(
                        season * 10_000L + 999,
                        LocalDate.of(season, 9, 1),
                        667L,
                        "FT"));
                when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, season))
                        .thenReturn(fixtures);
            }

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertEquals(10_000L, capturedPlayer().getEs0BaselineMilli());
            assertTrue(capturedSeasonInputs().stream().allMatch(input -> input.getTeamGames() == 38));
            verify(classificationRepository, never()).findById(1L);
        }

        @Test
        @DisplayName("포함 대회에 출전했고 평균 평점이 없으면 상장을 거부한다")
        void rejectsMissingRatingInIncludedCompetition() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(new SeasonCompetitionStats(
                            CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                            1, 1, 0, 0, null, 0, 90)));

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertTrue(exception.getMessage().contains("average rating missing"));
            verify(playerRepository, never()).save(any(Player.class));
        }

        @Test
        @DisplayName("클럽 대회의 분류 행이 없으면 조용히 제외하지 않고 상장을 거부한다")
        void rejectsUnclassifiedClubCompetition() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(tenPointLeagueStat(CLUB_TEAM_ID, 999L)));

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertTrue(exception.getMessage().contains("league classification not found"));
            verify(playerRepository, never()).save(any(Player.class));
        }

        @Test
        @DisplayName("선택한 최신 OPTA 묶음에 리그 행이 없으면 1.0으로 대체하지 않는다")
        void rejectsMissingLeagueStrengthInLatestVintage() {
            givenStandardListing(2023, 2024);
            when(strengthRepository.findBySourceAndSourceAsOfDateAndLeagueId(
                    "OPTA", STRENGTH_DATE, DOMESTIC_LEAGUE_ID))
                    .thenReturn(Optional.empty());

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertTrue(exception.getMessage().contains("league strength snapshot not found"));
            verify(playerRepository, never()).save(any(Player.class));
        }

    }

    @Nested
    @DisplayName("소속 구간과 팀 경기 분모")
    class AffiliationAndTeamGames {

        @Test
        @DisplayName("이적일 경기는 새 팀 구간에 넣어 두 팀의 공식 경기 수를 합산한다")
        void assignsTransferDayToNewTeam() {
            givenStandardListing(2023, 2024);
            long oldTeamId = 51L;
            long newTeamId = 48L;
            Team oldTeam = team(false);
            Team newTeam = team(false);
            when(teamRepository.findById(oldTeamId)).thenReturn(Optional.of(oldTeam));
            when(teamRepository.findById(newTeamId)).thenReturn(Optional.of(newTeam));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(
                            scorelessStat(oldTeamId, DOMESTIC_LEAGUE_ID),
                            scorelessStat(newTeamId, DOMESTIC_LEAGUE_ID)));
            when(listingDataProvider.fetchTransfers(EXTERNAL_PLAYER_ID))
                    .thenReturn(List.of(new TransferRecord(
                            LocalDate.of(2025, 2, 1), oldTeamId, newTeamId)));
            when(listingDataProvider.fetchTeamSeasonFixtures(oldTeamId, 2024))
                    .thenReturn(List.of(
                            fixture(1L, "2025-01-31", DOMESTIC_LEAGUE_ID, "FT"),
                            fixture(2L, "2025-02-01", DOMESTIC_LEAGUE_ID, "FT")));
            when(listingDataProvider.fetchTeamSeasonFixtures(newTeamId, 2024))
                    .thenReturn(List.of(
                            fixture(3L, "2025-01-31", DOMESTIC_LEAGUE_ID, "FT"),
                            fixture(4L, "2025-02-01", DOMESTIC_LEAGUE_ID, "FT"),
                            fixture(5L, "2025-02-02", DOMESTIC_LEAGUE_ID, "FT")));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertEquals(3, snapshotFor(2024).getTeamGames());
        }

        @Test
        @DisplayName("구간 안의 FT·AET·PEN과 포함 대회 경기만 분모에 센다")
        void countsOnlyFinishedIncludedFixturesInsideAffiliationPeriod() {
            givenStandardListing(2023, 2024);
            givenClassification(667L, EXCLUDED_FROM_ES0);
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024))
                    .thenReturn(List.of(
                            fixture(1L, "2024-08-10", DOMESTIC_LEAGUE_ID, "FT"),
                            fixture(2L, "2024-08-11", DOMESTIC_LEAGUE_ID, "AET"),
                            fixture(3L, "2024-08-12", DOMESTIC_LEAGUE_ID, "PEN"),
                            fixture(4L, "2024-08-13", DOMESTIC_LEAGUE_ID, "NS"),
                            fixture(5L, "2024-07-31", DOMESTIC_LEAGUE_ID, "FT"),
                            fixture(6L, "2025-06-01", DOMESTIC_LEAGUE_ID, "FT"),
                            fixture(7L, "2024-08-14", 667L, "FT")));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertEquals(3, snapshotFor(2024).getTeamGames());
        }

        @Test
        @DisplayName("통계의 팀이 이적 기록에서 만든 소속 구간에 없으면 상장을 거부한다")
        void rejectsStatTeamOutsideAffiliationPeriods() {
            givenStandardListing(2023, 2024);
            long unknownTeamId = 99L;
            Team unknownTeam = team(false);
            when(teamRepository.findById(unknownTeamId)).thenReturn(Optional.of(unknownTeam));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(scorelessStat(unknownTeamId, DOMESTIC_LEAGUE_ID)));
            when(listingDataProvider.fetchTransfers(EXTERNAL_PLAYER_ID))
                    .thenReturn(List.of(new TransferRecord(
                            LocalDate.of(2025, 2, 1), 51L, 48L)));

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertTrue(exception.getMessage().contains("stat teams not covered"));
            verify(playerRepository, never()).save(any(Player.class));
        }
    }

    @Test
    void previewsListingValuesWithoutWriting() {
        givenStandardListing(2023, 2024);

        var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertTrue(preview.valid());
        assertEquals(10_000L, preview.es0BaselineMilli());
        assertEquals(4_000L, preview.dividendUnit());
        verify(playerRepository, never()).save(any(Player.class));
        verifyNoInteractions(accountTransactionService, botProvisioningService, seasonInputRepository);
    }

    @Test
    void previewsIndependentFailuresTogether() {
        givenStandardListing(2023, 2024);
        when(playerRepository.existsByExternalPlayerId(EXTERNAL_PLAYER_ID)).thenReturn(true);
        when(strengthRepository.findLatestSourceAsOfDate("OPTA")).thenReturn(Optional.empty());

        var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertTrue(!preview.valid());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("DUPLICATE_LISTING") && check.status().equals("FAILED")));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("STRENGTH_SNAPSHOT") && check.status().equals("FAILED")));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("TEAM_GAMES_2024") && check.status().equals("PASSED")));
        verify(playerRepository, never()).save(any(Player.class));
    }

    @Test
    void previewDoesNotSaveMissingTeam() {
        givenStandardListing(2023, 2024);
        when(teamRepository.findById(CLUB_TEAM_ID)).thenReturn(Optional.empty());
        when(listingDataProvider.fetchTeam(CLUB_TEAM_ID)).thenReturn(
                new com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo(
                        CLUB_TEAM_ID, "Manchester City", false));

        var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertTrue(preview.valid());
        verify(teamRepository, never()).save(any(Team.class));
    }

    @Test
    void previewStillChecksTeamGamesWhenRatingIsMissing() {
        givenStandardListing(2023, 2024);
        when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                .thenReturn(List.of(new SeasonCompetitionStats(
                        CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 1, 1, 0, 0, null, 0, 90)));

        var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertTrue(!preview.valid());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("TEAM_GAMES_2024") && check.status().equals("PASSED")));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().startsWith("RATING_2024") && check.status().equals("FAILED")));
    }

    @Nested
    @DisplayName("봇 강도 변경")
    class ChangeBotIntensity {

        @Test
        @DisplayName("대문자 HIGH·LOW·OFF 외 강도는 INVALID_BOT_INTENSITY로 거절한다")
        void rejectsInvalidIntensity() {
            BusinessException exception = assertThrows(
                    BusinessException.class,
                    () -> service.changeBotIntensity(PLAYER_ID, "low")
            );

            assertEquals(ErrorCode.INVALID_BOT_INTENSITY, exception.getErrorCode());
            verify(playerRepository, never()).findWithLockById(anyLong());
        }

        @Test
        @DisplayName("봇 강도를 바꿀 선수가 없으면 PLAYER_NOT_FOUND를 반환한다")
        void rejectsMissingPlayer() {
            when(playerRepository.findWithLockById(99L)).thenReturn(Optional.empty());

            BusinessException exception = assertThrows(
                    BusinessException.class,
                    () -> service.changeBotIntensity(99L, "OFF")
            );

            assertEquals(ErrorCode.PLAYER_NOT_FOUND, exception.getErrorCode());
        }

        @Test
        @DisplayName("HIGH에서 LOW로 낮추면 기존 봇 활성 주문을 한 번 취소한다")
        void cancelsBotOrdersWhenLoweringFromHighToLow() {
            Player player = mock(Player.class);
            when(player.getBotIntensity()).thenReturn(BotIntensity.HIGH);
            when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

            service.changeBotIntensity(PLAYER_ID, "LOW");

            verify(player).changeBotIntensity(BotIntensity.LOW);
            verify(orderService).cancelActiveBotOrders(PLAYER_ID);
        }

        @Test
        @DisplayName("이미 OFF인 종목에도 OFF를 요청하면 기존 봇 활성 주문을 한 번 취소한다")
        void cancelsBotOrdersWhenTargetIsAlreadyOff() {
            Player player = mock(Player.class);
            when(player.getBotIntensity()).thenReturn(BotIntensity.OFF);
            when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

            service.changeBotIntensity(PLAYER_ID, "OFF");

            verify(player).changeBotIntensity(BotIntensity.OFF);
            verify(orderService).cancelActiveBotOrders(PLAYER_ID);
        }

        @Test
        @DisplayName("LOW에서 HIGH로 높일 때는 기존 봇 주문을 취소하지 않는다")
        void keepsBotOrdersWhenRaisingFromLowToHigh() {
            Player player = mock(Player.class);
            when(player.getBotIntensity()).thenReturn(BotIntensity.LOW);
            when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

            service.changeBotIntensity(PLAYER_ID, "HIGH");

            verify(player).changeBotIntensity(BotIntensity.HIGH);
            verify(orderService, never()).cancelActiveBotOrders(anyLong());
        }
    }

    @Test
    void changesTradingStatusUnderPlayerLock() {
        Player player = mock(Player.class);
        when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

        service.changeTradingStatus(PLAYER_ID, "SUSPENDED");

        verify(player).changeTradingStatus(PlayerStatus.SUSPENDED);
        verifyNoInteractions(orderService);
    }

    @Test
    void rejectsUnknownTradingStatusBeforeLocking() {
        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.changeTradingStatus(PLAYER_ID, "PAUSED"));

        assertEquals(ErrorCode.INVALID_TRADING_STATUS, exception.getErrorCode());
        verify(playerRepository, never()).findWithLockById(anyLong());
    }

    private void givenStandardListing(int olderSeason, int newerSeason) {
        when(seasonStatsProvider.fetchSeasons(EXTERNAL_PLAYER_ID))
                .thenReturn(List.of(olderSeason, newerSeason));
        when(seasonStatsProvider.providerKey()).thenReturn("API_FOOTBALL");

        Team club = team(false);
        when(teamRepository.findById(CLUB_TEAM_ID)).thenReturn(Optional.of(club));
        givenClassification(DOMESTIC_LEAGUE_ID, DOMESTIC_LEAGUE);

        when(strengthRepository.findLatestSourceAsOfDate("OPTA"))
                .thenReturn(Optional.of(STRENGTH_DATE));
        givenStrength(DOMESTIC_LEAGUE_ID, 1_000L);

        when(marketConfigService.getLong(anyString())).thenReturn(1_000L);
        when(marketConfigService.getLong("total_shares_value")).thenReturn(10_000L);
        when(listingDataProvider.fetchTransfers(EXTERNAL_PLAYER_ID)).thenReturn(List.of());

        for (int season : List.of(olderSeason, newerSeason)) {
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season))
                    .thenReturn(List.of(tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID)));
            when(listingDataProvider.fetchSeasonCalendar(season))
                    .thenReturn(List.of(calendar(season, DOMESTIC_LEAGUE_ID)));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, season))
                    .thenReturn(finishedFixtures(season, 38, DOMESTIC_LEAGUE_ID));
        }
    }

    private void givenClassification(long leagueId, CompetitionType type) {
        CompetitionClassification classification = mock(CompetitionClassification.class);
        when(classification.getCompetitionType()).thenReturn(type);
        when(classificationRepository.findById(leagueId)).thenReturn(Optional.of(classification));
    }

    private void givenStrength(long leagueId, long multiplierMilli) {
        LeagueStrengthSnapshot snapshot = mock(LeagueStrengthSnapshot.class);
        when(snapshot.getStrengthMultiplierMilli()).thenReturn(multiplierMilli);
        when(strengthRepository.findBySourceAndSourceAsOfDateAndLeagueId(
                "OPTA", STRENGTH_DATE, leagueId)).thenReturn(Optional.of(snapshot));
    }

    private Player capturedPlayer() {
        ArgumentCaptor<Player> captor = ArgumentCaptor.forClass(Player.class);
        verify(playerRepository).save(captor.capture());
        return captor.getValue();
    }

    @SuppressWarnings("unchecked")
    private List<Es0SeasonInputSnapshot> capturedSeasonInputs() {
        ArgumentCaptor<Iterable<Es0SeasonInputSnapshot>> captor =
                ArgumentCaptor.forClass(Iterable.class);
        verify(seasonInputRepository).saveAll(captor.capture());
        return StreamSupport.stream(captor.getValue().spliterator(), false).toList();
    }

    private Es0SeasonInputSnapshot snapshotFor(int season) {
        return capturedSeasonInputs().stream()
                .filter(snapshot -> snapshot.getSeasonYear() == season)
                .findFirst()
                .orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private ArgumentCaptor<List<EntryLine>> entryLinesCaptor() {
        return ArgumentCaptor.forClass(List.class);
    }

    private void assertSeasonInput(Es0SeasonInputSnapshot snapshot, int season) {
        assertAll(
                () -> assertEquals(PLAYER_ID, snapshot.getPlayerId()),
                () -> assertEquals(season, snapshot.getSeasonYear()),
                () -> assertEquals(380_000L, snapshot.getAdjustedScoreSumMilli()),
                () -> assertEquals(38, snapshot.getTeamGames()),
                () -> assertEquals("API_FOOTBALL", snapshot.getStatsProvider()),
                () -> assertEquals("OPTA", snapshot.getStrengthSource()),
                () -> assertEquals(STRENGTH_DATE, snapshot.getStrengthSourceAsOfDate())
        );
    }

    private void assertEntry(EntryLine line, com.dfkef.footballstock.economy.domain.TransactionReason reason,
                             com.dfkef.footballstock.economy.domain.AccountType accountType,
                             long cashDelta, long shareDelta) {
        assertAll(
                () -> assertEquals(reason, line.reason()),
                () -> assertEquals(accountType, line.accountType()),
                () -> assertEquals(cashDelta, line.cashDelta()),
                () -> assertEquals(shareDelta, line.shareDelta())
        );
    }

    private static ListingRequest haalandRequest() {
        return new ListingRequest(
                EXTERNAL_PLAYER_ID,
                "Erling Haaland",
                "https://media.api-sports.io/football/players/276.png",
                "Manchester City",
                "FW",
                200
        );
    }

    private static Team team(boolean national) {
        Team team = mock(Team.class);
        when(team.isNational()).thenReturn(national);
        return team;
    }

    private static SeasonCompetitionStats tenPointLeagueStat(long teamId, long leagueId) {
        return new SeasonCompetitionStats(
                teamId,
                leagueId,
                38,
                38,
                38,
                0,
                7_000,
                0,
                3_420
        );
    }

    private static SeasonCompetitionStats scorelessStat(long teamId, long leagueId) {
        return new SeasonCompetitionStats(
                teamId,
                leagueId,
                1,
                1,
                0,
                0,
                6_500,
                0,
                90
        );
    }

    private static SeasonCompetitionStats oneGoalStat(long teamId, long leagueId) {
        return new SeasonCompetitionStats(
                teamId,
                leagueId,
                1,
                1,
                1,
                0,
                6_500,
                0,
                90
        );
    }

    private static CompetitionCalendar calendar(int season, long leagueId) {
        return new CompetitionCalendar(
                leagueId,
                LocalDate.of(season, 8, 1),
                LocalDate.of(season + 1, 5, 31)
        );
    }

    private static List<TeamSeasonFixture> finishedFixtures(int season, int count, long leagueId) {
        LocalDate firstKickoff = LocalDate.of(season, 8, 1);
        return IntStream.range(0, count)
                .mapToObj(index -> new TeamSeasonFixture(
                        season * 10_000L + index,
                        firstKickoff.plusDays(index),
                        leagueId,
                        "FT"))
                .toList();
    }

    private static TeamSeasonFixture fixture(
            long fixtureId, String kickoffDate, long leagueId, String status) {
        return new TeamSeasonFixture(
                fixtureId,
                LocalDate.parse(kickoffDate),
                leagueId,
                status
        );
    }
}
