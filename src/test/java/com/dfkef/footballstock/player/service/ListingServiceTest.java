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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.bot.service.BotSetupService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.bot.service.BotOrderService;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.Es0SeasonInputSnapshot;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.domain.ListingCheckStatus;
import com.dfkef.footballstock.player.domain.ListingStatAction;
import com.dfkef.footballstock.player.domain.ListingStatReviewReason;
import com.dfkef.footballstock.player.domain.ListingStatReviewResolution;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.feed.provider.ManualPlayerDataProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.player.dto.SeasonAdjustedScoreSummary;
import com.dfkef.footballstock.player.provider.ListingDataProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.provider.PlayerSeasonStatsProvider;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.Es0SeasonInputSnapshotRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import com.dfkef.footballstock.user.service.NotificationService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 현재 자동 상장 조립 계약 테스트.
 * <p>
 * 기준 문서: {@code PLAYER-EXCHANGE-DESIGN.md} D3·D11·D26·D41·D44·D46,
 * {@code FORMULAS.md} §1·§2, {@code System Structure.md} §5.2,
 * {@code SCENARIOS.md} S1.
 */
@ExtendWith(OutputCaptureExtension.class)
class ListingServiceTest {

    private final Map<Long, CompetitionClassification> classificationRows = new HashMap<>();

    private static final long EXTERNAL_PLAYER_ID = 276L;
    private static final long PLAYER_ID = 42L;
    private static final long CLUB_TEAM_ID = 50L;
    private static final long DOMESTIC_LEAGUE_ID = 39L;
    private static final LocalDate STRENGTH_DATE = LocalDate.of(2026, 7, 24);
    private static final Instant NOW = Instant.parse("2026-07-29T09:00:00Z");

    private PlayerRepository playerRepository;
    private BotOrderService botOrderService;
    private TeamRepository teamRepository;
    private CompetitionClassificationRepository classificationRepository;
    private CompetitionRepository competitionRepository;
    private LeagueStrengthSnapshotRepository strengthRepository;
    private Es0SeasonInputSnapshotRepository seasonInputRepository;
    private MarketConfigService marketConfigService;
    private AccountTransactionService accountTransactionService;
    private BotSetupService botSetupService;
    private PlayerSeasonStatsProvider seasonStatsProvider;
    private ListingDataProvider listingDataProvider;
    private Player persistedPlayer;
    private ListingService service;
    private NotificationService notificationService;

    @BeforeEach
    void setUp() {
        playerRepository = mock(PlayerRepository.class);
        botOrderService = mock(BotOrderService.class);
        teamRepository = mock(TeamRepository.class);
        classificationRepository = mock(CompetitionClassificationRepository.class);
        competitionRepository = mock(CompetitionRepository.class);
        strengthRepository = mock(LeagueStrengthSnapshotRepository.class);
        seasonInputRepository = mock(Es0SeasonInputSnapshotRepository.class);
        marketConfigService = mock(MarketConfigService.class);
        accountTransactionService = mock(AccountTransactionService.class);
        botSetupService = mock(BotSetupService.class);
        seasonStatsProvider = mock(PlayerSeasonStatsProvider.class);
        listingDataProvider = mock(ListingDataProvider.class);
        persistedPlayer = mock(Player.class);
        notificationService = mock(NotificationService.class);

        when(persistedPlayer.getId()).thenReturn(PLAYER_ID);
        when(playerRepository.save(any(Player.class))).thenReturn(persistedPlayer);
        when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID)).thenReturn(
                new PlayerListingInfo(EXTERNAL_PLAYER_ID, "Erling Haaland", haalandRequest().photoUrl(),
                        haalandRequest().team(), haalandRequest().position(), CLUB_TEAM_ID, null));

        service = createService(NOW);
    }

    private ListingService createService(Instant now) {
        return new ListingService(
                playerRepository,
                botOrderService,
                teamRepository,
                classificationRepository,
                competitionRepository,
                strengthRepository,
                seasonInputRepository,
                marketConfigService,
                accountTransactionService,
                botSetupService,
                new StatScoreCalculator(),
                new HistoricalScoreNormalizer(),
                new Es0Calculator(),
                notificationService,
                Clock.fixed(now, ZoneOffset.UTC)
        );
    }

    @Nested
    @DisplayName("현재 구현된 자동 상장")
    class AutomaticListing {

        @Test
        void savesConfirmedCurrentLeagueOnTeam() {
            givenStandardListing(2023, 2024);
            Team club = Team.builder().apiFootballTeamId(CLUB_TEAM_ID)
                    .name("Manchester City").national(false).build();
            when(teamRepository.findById(CLUB_TEAM_ID)).thenReturn(Optional.of(club));
            when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID)).thenReturn(
                    new PlayerListingInfo(EXTERNAL_PLAYER_ID, "Erling Haaland", "photo.png",
                            "Manchester City", "Attacker", CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            JsonMapper mapper = JsonMapper.builder().build();
            assertEquals(DOMESTIC_LEAGUE_ID,
                    mapper.readTree(mapper.writeValueAsString(club)).path("currentLeagueId").asLong());
        }

        @Test
        @DisplayName("실제 상장은 요청의 표시 팀 대신 저장 직전에 확인한 팀을 사용한다")
        void usesRecheckedClubBeforeAnyListingWrites() {
            givenStandardListing(2023, 2024);
            when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID)).thenReturn(
                    new PlayerListingInfo(EXTERNAL_PLAYER_ID, "Erling Haaland", "confirmed.png", "Confirmed Club", "Attacker", 90001L, null));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            Player player = capturedPlayer();
            assertEquals("Confirmed Club", player.getTeam());
            assertEquals(90001L, player.getExternalTeamId());
            assertEquals("confirmed.png", player.getPhotoUrl());
            InOrder order = inOrder(playerRepository, listingDataProvider, teamRepository, accountTransactionService, botSetupService);
            order.verify(playerRepository).existsByExternalPlayerId(EXTERNAL_PLAYER_ID);
            order.verify(listingDataProvider).fetchPlayerListingInfo(EXTERNAL_PLAYER_ID);
            order.verify(playerRepository).save(any(Player.class));
        }

        @Test
        @DisplayName("저장 직전 소속 확인 실패는 팀·선수·발행·봇 저장 전에 중단한다")
        void stopsBeforeAnyWritesWhenCurrentClubCannotBeConfirmed() {
            givenStandardListing(2023, 2024);
            when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID))
                    .thenThrow(new IllegalStateException("Current club is unresolved"));

            assertThrows(IllegalStateException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider));

            verify(playerRepository, never()).save(any());
            verify(teamRepository, never()).save(any());
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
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
            verify(botSetupService, never()).setupBots(any(Player.class), any());
        }

        @Test
        @DisplayName("선수 저장과 주식 발행 기록 뒤 저장된 선수로 봇 초기 자산을 배정한다")
        void provisionsBotsWithTheSavedPlayer() {
            givenStandardListing(2023, 2024);

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            InOrder inOrder = inOrder(accountTransactionService, botSetupService);
            inOrder.verify(accountTransactionService).record(
                    isNull(),
                    argThat(lines -> lines.size() == 2
                            && lines.stream().allMatch(line -> line.reason() == SHARE_ISSUE))
            );
            inOrder.verify(botSetupService).setupBots(eq(persistedPlayer), any());
        }

        @Test
        @DisplayName("두 시즌 통계로 E[S]₀와 D를 계산해 Player에 동결하고 저장된 ID를 반환한다")
        void freezesCalculatedListingValuesAndReturnsId() {
            givenStandardListing(2023, 2024);

            long result = service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider).playerId();

            Player saved = capturedPlayer();
            assertAll(
                    () -> assertEquals(PLAYER_ID, result),
                    () -> assertEquals(EXTERNAL_PLAYER_ID, saved.getExternalPlayerId()),
                    () -> assertEquals("Erling Haaland", saved.getName()),
                    () -> assertEquals("Manchester City", saved.getTeam()),
                    () -> assertEquals("FW", saved.getPosition()),
                    () -> assertEquals(200_000, saved.getMarketValueEurK()),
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

        @ParameterizedTest
        @CsvSource({"2026-06-30T23:59:59Z,2023,2024", "2026-07-01T00:00:00Z,2024,2025"})
        void selectsCompletedSeasonsAtJulyBoundary(String now, int older, int recent) {
            givenStandardListing(older, recent);
            when(seasonStatsProvider.fetchSeasons(EXTERNAL_PLAYER_ID))
                    .thenReturn(List.of(2026, 2025, 2024, 2023));
            service = createService(Instant.parse(now));
            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);
            verify(seasonStatsProvider).fetchSeasonStats(EXTERNAL_PLAYER_ID, older);
            verify(seasonStatsProvider).fetchSeasonStats(EXTERNAL_PLAYER_ID, recent);
            verify(seasonStatsProvider, never()).fetchSeasonStats(EXTERNAL_PLAYER_ID, recent + 1);
            assertEquals(List.of(recent, older), capturedSeasonInputs().stream()
                    .map(Es0SeasonInputSnapshot::getSeasonYear).toList());
        }

        @Test
        void freezesDifferentSeasonScoresGamesAndAppearances() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023)).thenReturn(List.of(
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 10, 10, 10, 0, 7_000, 0, 900)));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 30, 30, 30, 0, 7_000, 0, 2700)));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2023))
                    .thenReturn(finishedFixtures(2023, 20, DOMESTIC_LEAGUE_ID));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024))
                    .thenReturn(finishedFixtures(2024, 40, DOMESTIC_LEAGUE_ID));
            var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);
            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);
            Player player = capturedPlayer();
            assertEquals(6_750L, player.getEs0BaselineMilli());
            assertEquals(5_925L, player.getDividendUnit());
            assertEquals(preview.es0BaselineMilli(), player.getEs0BaselineMilli());
            assertEquals(preview.dividendUnit(), player.getDividendUnit());
            Map<Integer, Es0SeasonInputSnapshot> inputs = capturedSeasonInputs().stream().collect(
                    Collectors.toMap(Es0SeasonInputSnapshot::getSeasonYear, Function.identity()));
            assertEquals(100_000L, inputs.get(2023).getAdjustedScoreSumMilli());
            assertEquals(20, inputs.get(2023).getTeamGames());
            assertEquals(10, inputs.get(2023).getAppearances());
            assertEquals(300_000L, inputs.get(2024).getAdjustedScoreSumMilli());
            assertEquals(40, inputs.get(2024).getTeamGames());
            assertEquals(30, inputs.get(2024).getAppearances());
            verify(seasonInputRepository).saveCompetition(PLAYER_ID, 2023, DOMESTIC_LEAGUE_ID);
            verify(seasonInputRepository).saveCompetition(PLAYER_ID, 2024, DOMESTIC_LEAGUE_ID);
            verify(botSetupService).setupBots(eq(persistedPlayer), argThat(summaries ->
                    summaries.get(0).seasonYear() == 2024 && summaries.get(0).appearances() == 30
                            && summaries.get(0).teamGames() == 40 && summaries.get(1).appearances() == 10));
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

            assertEquals(388_200L, snapshotFor(2024).getAdjustedScoreSumMilli());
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
                        "OFC_CHAMPIONS_LEAGUE",
                        "FIFA_CLUB_WORLD_CUP"
                }
        )
        @DisplayName("대륙 클럽대항전은 리그 강도 행을 조회하지 않고 대회 factor만 사용한다")
        void continentalCompetitionUsesOnlyItsFactor(CompetitionType competitionType) {
            givenStandardListing(2023, 2024);
            givenClassification(2L, competitionType);
            when(marketConfigService.getLong(competitionType.name())).thenReturn(1_100L);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023))
                    .thenReturn(List.of(tenPointLeagueStat(CLUB_TEAM_ID, 2L)));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(tenPointLeagueStat(CLUB_TEAM_ID, 2L)));
            when(listingDataProvider.fetchSeasonCalendar(2023))
                    .thenReturn(List.of(calendar(2023, 2L)));
            when(listingDataProvider.fetchSeasonCalendar(2024))
                    .thenReturn(List.of(calendar(2024, 2L)));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2023))
                    .thenReturn(finishedFixtures(2023, 38, 2L));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024))
                    .thenReturn(finishedFixtures(2024, 38, 2L));

            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertEquals(10_900L, capturedPlayer().getEs0BaselineMilli());
            assertEquals(414_200L, snapshotFor(2024).getAdjustedScoreSumMilli());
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
        @DisplayName("포함 대회의 평점 검토가 미해결이면 업무 예외로 상장을 거부한다")
        void rejectsMissingRatingInIncludedCompetition() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(new SeasonCompetitionStats(
                            CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                            1, 1, 0, 0, null, 0, 90)));

            BusinessException exception = assertThrows(
                    BusinessException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertEquals(ErrorCode.LISTING_REVIEW_REQUIRED, exception.getErrorCode());
            verify(playerRepository, never()).save(any(Player.class));
            verify(teamRepository, never()).save(any(Team.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
        }

        @Test
        @DisplayName("미분류 대회를 제외한 뒤 계산할 대회가 없으면 데이터 부족으로 상장을 거부한다")
        void rejectsListingWhenNoClassifiedCompetitionRemains() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                    .thenReturn(List.of(tenPointLeagueStat(CLUB_TEAM_ID, 999L)));

            BusinessException exception = assertThrows(
                    BusinessException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider)
            );

            assertEquals(ErrorCode.LISTING_DATA_INSUFFICIENT, exception.getErrorCode());
            verify(playerRepository, never()).save(any(Player.class));
            verify(teamRepository, never()).save(any(Team.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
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
        void countsDuplicateFinishedFixtureIdOnlyOnce() {
            givenStandardListing(2023, 2024);
            TeamSeasonFixture duplicate = fixture(1L, "2024-08-10", DOMESTIC_LEAGUE_ID, "FT");
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024)).thenReturn(List.of(
                    duplicate, duplicate, fixture(2L, "2024-08-11", DOMESTIC_LEAGUE_ID, "FT")));
            service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider);
            assertEquals(2, snapshotFor(2024).getTeamGames());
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

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void previewJsonIncludesActualSourcesAndSelectedStrengthDate(boolean missingTeam) {
        givenStandardListing(2023, 2024);
        when(seasonStatsProvider.providerKey()).thenReturn("TEST_STATS_PROVIDER");
        if (missingTeam) {
            when(teamRepository.findById(CLUB_TEAM_ID)).thenReturn(Optional.empty());
            when(listingDataProvider.fetchTeam(CLUB_TEAM_ID))
                    .thenReturn(new TeamInfo(CLUB_TEAM_ID, "Manchester City", false));
        }

        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);
        JsonMapper mapper = JsonMapper.builder().build();
        JsonNode response = mapper.readTree(mapper.writeValueAsString(preview));

        assertTrue(preview.valid());
        assertEquals("TEST_STATS_PROVIDER", response.path("statsProvider").asText());
        assertEquals("OPTA", response.path("strengthSource").asText());
        assertEquals(STRENGTH_DATE.toString(), response.path("strengthSourceAsOfDate").asText());
        assertEquals(10_000L, response.path("es0BaselineMilli").asLong());
        assertEquals(4_000L, response.path("dividendUnit").asLong());
        assertEquals(20_000L, response.path("listingPricePt").asLong());
        assertEquals("PASSED", response.path("checks").get(0).path("status").asText());
        verify(strengthRepository, times(1)).findLatestSourceAsOfDate("OPTA");
        verify(playerRepository, never()).save(any(Player.class));
        verify(teamRepository, never()).save(any(Team.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void previewWithoutCatalogOrStrengthKeepsUnknownValuesNull() {
        givenStandardListing(2023, 2024);
        classificationRows.remove(DOMESTIC_LEAGUE_ID);
        when(strengthRepository.findLatestSourceAsOfDate("OPTA")).thenReturn(Optional.empty());

        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);
        JsonMapper mapper = JsonMapper.builder().build();
        JsonNode response = mapper.readTree(mapper.writeValueAsString(preview));

        assertFalse(preview.valid());
        assertNull(preview.es0BaselineMilli());
        assertNull(preview.dividendUnit());
        assertTrue(preview.seasons().isEmpty());
        assertTrue(response.has("strengthSourceAsOfDate"));
        assertTrue(response.path("strengthSourceAsOfDate").isNull());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().startsWith("CLASSIFICATION_") && check.status() == ListingCheckStatus.SKIPPED));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("STRENGTH_SNAPSHOT") && check.status() == ListingCheckStatus.FAILED));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("LISTING_VALUES") && check.status() == ListingCheckStatus.SKIPPED));
        verify(playerRepository, never()).save(any(Player.class));
        verify(teamRepository, never()).save(any(Team.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void previewIncludesOnlyCompetitionsUsedForSeasonCalculation() {
        givenStandardListing(2023, 2024);
        Team nationalTeam = team(true);
        when(teamRepository.findById(10L)).thenReturn(Optional.of(nationalTeam));
        givenClassification(667L, EXCLUDED_FROM_ES0);
        for (int season : List.of(2023, 2024)) {
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season)).thenReturn(List.of(
                    tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID),
                    new SeasonCompetitionStats(10L, 1L, 3, 1, 0, 0, null, 0, 120),
                    new SeasonCompetitionStats(CLUB_TEAM_ID, 667L, 3, 1, 0, 0, null, 0, 120)));
        }

        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertTrue(preview.valid());
        assertEquals(2, preview.seasons().size());
        preview.seasons().forEach(season ->
                assertEquals(Set.of(DOMESTIC_LEAGUE_ID), season.competitionIds()));
        assertEquals(10_000L, preview.es0BaselineMilli());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().startsWith("CLASSIFICATION_") && check.status() == ListingCheckStatus.SKIPPED));
        verify(classificationRepository, never()).findById(1L);
        verify(playerRepository, never()).save(any(Player.class));
        verify(teamRepository, never()).save(any(Team.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void previewRejectsEmptyIncludedCompetitionSetEvenWhenStrengthExists() {
        givenStandardListing(2023, 2024);
        classificationRows.remove(DOMESTIC_LEAGUE_ID);

        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertFalse(preview.valid());
        assertNull(preview.es0BaselineMilli());
        assertNull(preview.dividendUnit());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().startsWith("CLASSIFICATION_") && check.status() == ListingCheckStatus.SKIPPED));
        verify(playerRepository, never()).save(any(Player.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void previewDoesNotReplaceMissingLeagueStrengthWithDefaultMultiplier() {
        givenStandardListing(2023, 2024);
        when(strengthRepository.findBySourceAndSourceAsOfDateAndLeagueId(
                "OPTA", STRENGTH_DATE, DOMESTIC_LEAGUE_ID)).thenReturn(Optional.empty());

        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertFalse(preview.valid());
        assertNull(preview.es0BaselineMilli());
        assertNull(preview.dividendUnit());
        assertTrue(preview.seasons().isEmpty());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().startsWith("SCORE_") && check.status() == ListingCheckStatus.FAILED));
        verify(playerRepository, never()).save(any(Player.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void listingRechecksStrengthAfterSuccessfulPreviewBeforeAnyWrites() {
        givenStandardListing(2023, 2024);
        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);
        assertTrue(preview.valid());
        when(strengthRepository.findLatestSourceAsOfDate("OPTA")).thenReturn(Optional.empty());

        IllegalStateException exception = assertThrows(IllegalStateException.class,
                () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider));

        assertTrue(exception.getMessage().contains("league strength snapshot not found"));
        verify(playerRepository, never()).save(any(Player.class));
        verify(teamRepository, never()).save(any(Team.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void listingRechecksClassificationAfterSuccessfulPreviewBeforeAnyWrites() {
        givenStandardListing(2023, 2024);
        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);
        assertTrue(preview.valid());
        classificationRows.remove(DOMESTIC_LEAGUE_ID);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider));

        assertEquals(ErrorCode.LISTING_DATA_INSUFFICIENT, exception.getErrorCode());
        verify(playerRepository, never()).save(any(Player.class));
        verify(teamRepository, never()).save(any(Team.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void previewDoesNotCalculateTwoSeasonValuesWhenSeasonStatsFetchFails() {
        givenStandardListing(2023, 2024);
        when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                .thenThrow(new IllegalStateException("Season stats unavailable"));

        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertFalse(preview.valid());
        assertNull(preview.es0BaselineMilli());
        assertNull(preview.dividendUnit());
        assertEquals(1, preview.seasons().size());
        assertEquals(2023, preview.seasons().getFirst().seasonYear());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("SEASON_STATS_2024") && check.status() == ListingCheckStatus.FAILED));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("SCORE_2024") && check.status() == ListingCheckStatus.SKIPPED));
        verify(playerRepository, never()).save(any(Player.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void previewRequiresTwoCompletedSeasons() {
        givenStandardListing(2023, 2024);
        when(seasonStatsProvider.fetchSeasons(EXTERNAL_PLAYER_ID)).thenReturn(List.of(2024));

        AdminPlayerResponse.ListingPreview preview = service.previewListing(
                haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertFalse(preview.valid());
        assertNull(preview.es0BaselineMilli());
        assertNull(preview.dividendUnit());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("ELIGIBLE_SEASONS") && check.status() == ListingCheckStatus.FAILED));
        verify(playerRepository, never()).save(any(Player.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    @Test
    void previewsIndependentFailuresTogether() {
        givenStandardListing(2023, 2024);
        when(playerRepository.existsByExternalPlayerId(EXTERNAL_PLAYER_ID)).thenReturn(true);
        when(strengthRepository.findLatestSourceAsOfDate("OPTA")).thenReturn(Optional.empty());

        var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertTrue(!preview.valid());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("DUPLICATE_LISTING") && check.status() == ListingCheckStatus.FAILED));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("STRENGTH_SNAPSHOT") && check.status() == ListingCheckStatus.FAILED));
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("TEAM_GAMES_2024") && check.status() == ListingCheckStatus.PASSED));
        verify(playerRepository, never()).save(any(Player.class));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void previewStillChecksTeamGamesWhenRatingIsMissing(boolean missingGames) {
        givenStandardListing(2023, 2024);
        when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024))
                .thenReturn(List.of(new SeasonCompetitionStats(
                        CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 1, 1, 0, 0, null, 0, 90)));
        if (missingGames) {
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024)).thenReturn(List.of());
        }

        var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertTrue(!preview.valid());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("TEAM_GAMES_2024") && check.status() ==
                        (missingGames ? ListingCheckStatus.FAILED : ListingCheckStatus.PASSED)));
        assertNull(preview.es0BaselineMilli());
        assertNull(preview.dividendUnit());
        assertEquals(ListingStatReviewResolution.REVIEW_REQUIRED, preview.statReviews().getFirst().resolution());
        assertEquals(ListingStatReviewReason.MISSING_RATING, preview.statReviews().getFirst().reason());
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
            verify(botOrderService).cancelActiveBotOrders(PLAYER_ID);
        }

        @Test
        @DisplayName("이미 OFF인 종목에도 OFF를 요청하면 기존 봇 활성 주문을 한 번 취소한다")
        void cancelsBotOrdersWhenTargetIsAlreadyOff() {
            Player player = mock(Player.class);
            when(player.getBotIntensity()).thenReturn(BotIntensity.OFF);
            when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

            service.changeBotIntensity(PLAYER_ID, "OFF");

            verify(player).changeBotIntensity(BotIntensity.OFF);
            verify(botOrderService).cancelActiveBotOrders(PLAYER_ID);
        }

        @Test
        @DisplayName("LOW에서 HIGH로 높일 때는 기존 봇 주문을 취소하지 않는다")
        void keepsBotOrdersWhenRaisingFromLowToHigh() {
            Player player = mock(Player.class);
            when(player.getBotIntensity()).thenReturn(BotIntensity.LOW);
            when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

            service.changeBotIntensity(PLAYER_ID, "HIGH");

            verify(player).changeBotIntensity(BotIntensity.HIGH);
            verify(botOrderService, never()).cancelActiveBotOrders(anyLong());
        }
    }

    @Test
    void notifiesHoldersOnlyWhenTradingStatusChanges() {
        Player player = mock(Player.class);
        when(player.getStatus()).thenReturn(PlayerStatus.LISTED);
        when(player.getName()).thenReturn("손흥민");
        when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

        service.changeTradingStatus(PLAYER_ID, "SUSPENDED", "자료 수집 중단");

        verify(notificationService).notifyPlayerStatusChanged(PLAYER_ID, "손흥민", PlayerStatus.SUSPENDED);
        when(player.getStatus()).thenReturn(PlayerStatus.SUSPENDED);
        service.changeTradingStatus(PLAYER_ID, "SUSPENDED", "자료 확인 중");
        verify(notificationService, times(1)).notifyPlayerStatusChanged(PLAYER_ID, "손흥민", PlayerStatus.SUSPENDED);
    }

    @Test
    void changesTradingStatusUnderPlayerLock() {
        Player player = mock(Player.class);
        when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));

        service.changeTradingStatus(PLAYER_ID, "SUSPENDED");

        verify(player).changeTradingStatus(PlayerStatus.SUSPENDED, null, NOW);
        verifyNoInteractions(botOrderService);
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

    @Test
    void previewFailsCurrentClubCheckWithoutSavingWhenClubIsUnresolved() {
        givenStandardListing(2023, 2024);
        when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID))
                .thenThrow(new IllegalStateException("Current club unresolved"));

        AdminPlayerResponse.ListingPreview preview =
                service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

        assertFalse(preview.valid());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("CURRENT_CLUB") && check.status() == ListingCheckStatus.FAILED));
        verify(playerRepository, never()).save(any());
        verifyNoInteractions(botSetupService, accountTransactionService);
    }

    @Test
    void rechecksSelectedClubForPreviewAndActualListingBeforeWrites() {
        givenStandardListing(2023, 2024);
        ListingRequest request = new ListingRequest(EXTERNAL_PLAYER_ID, "Client name", "client-photo",
                "Client team", "FW", 200_000, 50L);
        when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID, 50L)).thenReturn(
                new PlayerListingInfo(EXTERNAL_PLAYER_ID, "Player", "verified-photo", "Verified club", "Attacker",
                        50L, 39L));

        assertTrue(service.previewListing(request, seasonStatsProvider, listingDataProvider).valid());
        verify(playerRepository, never()).save(any());
        service.listPlayer(request, seasonStatsProvider, listingDataProvider);

        ArgumentCaptor<Player> playerCaptor = ArgumentCaptor.forClass(Player.class);
        verify(playerRepository).save(playerCaptor.capture());
        assertEquals(50L, playerCaptor.getValue().getExternalTeamId());
        assertEquals("Verified club", playerCaptor.getValue().getTeam());
        verify(listingDataProvider, times(2)).fetchPlayerListingInfo(EXTERNAL_PLAYER_ID, 50L);
    }

    @Test
    void rejectsInvalidSelectedClubBeforeAnyListingWrites() {
        when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID, 999L))
                .thenThrow(new BusinessException(ErrorCode.INVALID_CURRENT_CLUB));
        ListingRequest request = new ListingRequest(EXTERNAL_PLAYER_ID, "Player", "photo", "Team", "FW",
                200_000, 999L);

        assertThrows(BusinessException.class, () -> service.listPlayer(request, seasonStatsProvider, listingDataProvider));

        verify(playerRepository, never()).save(any());
        verify(teamRepository, never()).save(any());
        verifyNoInteractions(seasonStatsProvider, botSetupService, accountTransactionService);
    }

    @Test
    void changesOnlyCurrentProfileUnderPlayerLockForAdministratorSelection() {
        Player player = Player.builder().externalPlayerId(EXTERNAL_PLAYER_ID).name("Player")
                .photoUrl("old-photo").team("Old club").position("FW").marketValueEurK(200_000)
                .listingPrice(20_000L).dividendUnit(4_000L).totalShares(10_000L).build();
        when(playerRepository.findWithLockById(PLAYER_ID)).thenReturn(Optional.of(player));
        Team club = Team.builder().apiFootballTeamId(50L).name("Verified club").national(false).build();
        when(teamRepository.findById(50L)).thenReturn(Optional.of(club));
        when(listingDataProvider.fetchPlayerListingInfo(EXTERNAL_PLAYER_ID, 50L)).thenReturn(
                new PlayerListingInfo(EXTERNAL_PLAYER_ID, "Player", "verified-photo", "Verified club", "Attacker",
                        50L, 39L));

        service.changeCurrentClub(PLAYER_ID, 50L, listingDataProvider);

        InOrder order = inOrder(playerRepository, listingDataProvider);
        order.verify(playerRepository).findWithLockById(PLAYER_ID);
        order.verify(listingDataProvider).fetchPlayerListingInfo(EXTERNAL_PLAYER_ID, 50L);
        assertEquals(50L, player.getExternalTeamId());
        assertEquals("Verified club", player.getTeam());
        assertEquals("Attacker", player.getPosition());
        assertEquals("verified-photo", player.getPhotoUrl());
        assertEquals(39L, club.getCurrentLeagueId());
        assertEquals(20_000L, player.getListingPrice());
        assertEquals(4_000L, player.getDividendUnit());
        verifyNoInteractions(botSetupService, accountTransactionService, seasonInputRepository);
    }

    private void givenClassification(long leagueId, CompetitionType type) {
        CompetitionClassification classification = mock(CompetitionClassification.class);
        when(classification.getApiFootballLeagueId()).thenReturn(leagueId);
        when(classification.getCompetitionType()).thenReturn(type);
        classificationRows.put(leagueId, classification);
        when(classificationRepository.findAll()).thenAnswer(invocation -> List.copyOf(classificationRows.values()));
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
                () -> assertEquals(38, snapshot.getAppearances()),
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

    @ParameterizedTest
    @CsvSource({"200000,20000", "500,50", "505,50", "10,1"})
    void listingAndPreviewConvertKToSamePrice(int marketValueEurK, long expectedPricePt) {
        givenStandardListing(2023, 2024);
        ListingRequest request = haalandRequest(marketValueEurK);

        AdminPlayerResponse.ListingPreview preview =
                service.previewListing(request, seasonStatsProvider, listingDataProvider);
        verify(playerRepository, never()).save(any(Player.class));
        service.listPlayer(request, seasonStatsProvider, listingDataProvider);

        Player saved = capturedPlayer();
        assertTrue(preview.valid());
        assertEquals(expectedPricePt, preview.listingPricePt());
        assertEquals(expectedPricePt, saved.getListingPrice());
        assertEquals(marketValueEurK, saved.getMarketValueEurK());
        assertEquals(preview.dividendUnit(), saved.getDividendUnit());
    }

    @ParameterizedTest
    @ValueSource(ints = {9, 0, -1})
    void rejectsBodyValueBelowTenKBeforeExternalCallsOrWrites(int marketValueEurK) {
        givenStandardListing(2023, 2024);
        ListingRequest request = haalandRequest(marketValueEurK);

        assertThrows(IllegalArgumentException.class,
                () -> service.listPlayer(request, seasonStatsProvider, listingDataProvider));
        assertThrows(IllegalArgumentException.class,
                () -> service.previewListing(request, seasonStatsProvider, listingDataProvider));
        assertThrows(IllegalArgumentException.class,
                () -> service.getListingRequest(EXTERNAL_PLAYER_ID, marketValueEurK, listingDataProvider));

        verifyNoInteractions(seasonStatsProvider, listingDataProvider, accountTransactionService, botSetupService);
        verify(playerRepository, never()).save(any(Player.class));
    }

    @Test
    void manualListingKeepsKInputAndUsesSharedPriceCalculation() {
        givenStandardListing(2023, 2024);
        ListingRequest request = haalandRequest(505);
        List<ManualListingRequest.SeasonStatsInput> seasonStats = List.of(2023, 2024).stream()
                .map(season -> new ManualListingRequest.SeasonStatsInput(season,
                        List.of(tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID),
                                tenPointLeagueStat(CLUB_TEAM_ID, 999L))))
                .toList();
        List<ManualListingRequest.SeasonCalendarInput> calendars = List.of(2023, 2024).stream()
                .map(season -> new ManualListingRequest.SeasonCalendarInput(season,
                        List.of(calendar(season, DOMESTIC_LEAGUE_ID))))
                .toList();
        ManualListingRequest manualRequest = new ManualListingRequest(request, seasonStats,
                List.of(new TeamInfo(CLUB_TEAM_ID, "Manchester City", false)), List.of(), calendars);
        String fixturesCsv = List.of(2023, 2024).stream()
                .flatMap(season -> finishedFixtures(season, 38, DOMESTIC_LEAGUE_ID).stream()
                        .map(fixture -> "%d,%d,%d,%s,%d,%s".formatted(CLUB_TEAM_ID, season,
                                fixture.externalFixtureId(), fixture.kickoffDate(),
                                fixture.leagueId(), fixture.statusShort())))
                .collect(Collectors.joining("\n",
                        "teamId,seasonYear,externalFixtureId,kickoffDate,leagueId,statusShort\n", "\n"));
        MockMultipartFile file = new MockMultipartFile("teamSeasonFixturesCsv", "fixtures.csv",
                "text/csv", fixturesCsv.getBytes(StandardCharsets.UTF_8));
        ListingService listingServiceSpy = spy(service);
        ManualListingService manualService = new ManualListingService(listingServiceSpy);

        AdminPlayerResponse.ListingResult result = manualService.listPlayer(manualRequest, file);
        ArgumentCaptor<ManualPlayerDataProvider> providerCaptor =
                ArgumentCaptor.forClass(ManualPlayerDataProvider.class);
        verify(listingServiceSpy).listPlayer(
                eq(request), providerCaptor.capture(), providerCaptor.capture());
        ManualPlayerDataProvider manualProvider = providerCaptor.getValue();
        AdminPlayerResponse.ListingPreview preview =
                service.previewListing(request, manualProvider, manualProvider);

        Player saved = capturedPlayer();
        assertEquals(505, saved.getMarketValueEurK());
        assertEquals(50L, saved.getListingPrice());
        assertEquals(saved.getListingPrice(), preview.listingPricePt());
        assertEquals(saved.getDividendUnit(), preview.dividendUnit());
        assertTrue(preview.valid());
        assertEquals("MANUAL", preview.statsProvider());
        assertEquals(2, result.warnings().size());
        assertEquals(preview.warnings(), result.warnings());
    }

    @Test
    void unclassifiedStatsAreExcludedWithoutChangingListingValues() {
        givenStandardListing(2023, 2024);
        for (int season : List.of(2023, 2024)) {
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season)).thenReturn(List.of(
                    tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID),
                    new SeasonCompetitionStats(CLUB_TEAM_ID, 999L, 10, 10, 100, 100, null, 0, 900)));
        }

        AdminPlayerResponse.ListingPreview preview =
                service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);
        assertTrue(preview.valid());
        JsonNode result = listingJson(service.listPlayer(
                haalandRequest(), seasonStatsProvider, listingDataProvider));
        assertEquals(PLAYER_ID, result.path("playerId").asLong());
        assertEquals(2, result.path("warnings").size());
        assertEquals(2023, result.path("warnings").get(0).path("seasonYear").asInt());
        assertEquals(999L, result.path("warnings").get(0).path("competitionId").asLong());
        assertEquals(listingJson(preview).path("warnings"), result.path("warnings"));
        assertEquals(10_000L, capturedPlayer().getEs0BaselineMilli());
        assertEquals(4_000L, capturedPlayer().getDividendUnit());
        assertSeasonInput(snapshotFor(2023), 2023);
        assertSeasonInput(snapshotFor(2024), 2024);
        ArgumentCaptor<List<SeasonAdjustedScoreSummary>> summaries =
                ArgumentCaptor.forClass(List.class);
        verify(botSetupService).setupBots(any(Player.class), summaries.capture());
        summaries.getValue().forEach(summary -> {
            assertEquals(38, summary.appearances());
            assertEquals(38, summary.teamGames());
            assertEquals(Set.of(DOMESTIC_LEAGUE_ID), summary.competitionIds());
        });
        verify(seasonInputRepository, never()).saveCompetition(anyLong(), any(Integer.class), eq(999L));
    }

    @Test
    void fixtureOnlyWarningsIgnoreUnfinishedAndOutOfPeriodGames() {
        givenStandardListing(2023, 2024);
        List<TeamSeasonFixture> fixtures = new ArrayList<>(finishedFixtures(2024, 38, DOMESTIC_LEAGUE_ID));
        fixtures.add(fixture(9001L, "2024-09-01", 999L, "FT"));
        fixtures.add(fixture(9002L, "2024-09-02", 999L, "FT"));
        fixtures.add(fixture(9003L, "2024-09-03", 998L, "NS"));
        fixtures.add(fixture(9004L, "2026-09-03", 997L, "FT"));
        when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024)).thenReturn(fixtures);

        AdminPlayerResponse.ListingPreview preview =
                service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);
        assertTrue(preview.valid());
        assertTrue(preview.checks().stream().anyMatch(check ->
                check.code().equals("CLASSIFICATION_FIXTURE_2024_999")
                        && check.status() == ListingCheckStatus.SKIPPED));
        JsonNode warnings = listingJson(preview).path("warnings");
        assertEquals(1, warnings.size());
        assertEquals(999L, warnings.get(0).path("competitionId").asLong());
        assertEquals(38, preview.seasons().getFirst().teamGames());
        assertEquals(warnings, listingJson(service.listPlayer(
                haalandRequest(), seasonStatsProvider, listingDataProvider)).path("warnings"));
    }

    @Test
    void successfulListingReturnsAnEmptyWarningArray() {
        givenStandardListing(2023, 2024);
        JsonNode result = listingJson(service.listPlayer(
                haalandRequest(), seasonStatsProvider, listingDataProvider));
        assertTrue(result.path("warnings").isArray());
        assertEquals(0, result.path("warnings").size());
        assertEquals(PLAYER_ID, result.path("playerId").asLong());
    }

    @Test
    void classificationReadFailureIsNotAnUnclassifiedWarning() {
        givenStandardListing(2023, 2024);
        when(classificationRepository.findAll()).thenThrow(new IllegalStateException("classification DB unavailable"));
        assertThrows(IllegalStateException.class,
                () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider));
        verify(playerRepository, never()).save(any(Player.class));
        verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
    }

    private JsonNode listingJson(Object value) {
        JsonMapper mapper = JsonMapper.builder().build();
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    @Test
    void warningsAreUniqueAcrossStatsAndFixturesAndSortedBySeasonAndCompetition() {
        givenStandardListing(2023, 2024);
        for (int season : List.of(2023, 2024)) {
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season)).thenReturn(List.of(
                    tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID),
                    tenPointLeagueStat(CLUB_TEAM_ID, 999L), tenPointLeagueStat(CLUB_TEAM_ID, 998L)));
            List<TeamSeasonFixture> fixtures = new ArrayList<>(finishedFixtures(season, 38, DOMESTIC_LEAGUE_ID));
            fixtures.add(fixture(season * 100L, season + "-09-01", 999L, "FT"));
            fixtures.add(fixture(season * 100L + 1, season + "-09-02", 998L, "FT"));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, season)).thenReturn(fixtures);
        }
        AdminPlayerResponse.ListingResult result = service.listPlayer(
                haalandRequest(), seasonStatsProvider, listingDataProvider);
        assertEquals(List.of(2023, 2023, 2024, 2024),
                result.warnings().stream().map(AdminPlayerResponse.ListingWarning::seasonYear).toList());
        assertEquals(List.of(998L, 999L, 998L, 999L),
                result.warnings().stream().map(AdminPlayerResponse.ListingWarning::competitionId).toList());
        verify(classificationRepository, times(1)).findAll();
    }

    @Test
    void listingUsesCurrentClassificationAfterPreviewWithoutRevivingExcludedValues() {
        givenStandardListing(2023, 2024);
        givenClassification(45L, DOMESTIC_CUP_PRIMARY);
        for (int season : List.of(2023, 2024)) {
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season)).thenReturn(List.of(
                    tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID), oneGoalStat(CLUB_TEAM_ID, 45L)));
        }
        assertTrue(service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider).valid());
        classificationRows.remove(45L);
        AdminPlayerResponse.ListingResult result = service.listPlayer(
                haalandRequest(), seasonStatsProvider, listingDataProvider);
        assertEquals(2, result.warnings().size());
        assertEquals(10_000L, capturedPlayer().getEs0BaselineMilli());
        verify(classificationRepository, times(2)).findAll();
    }

    @Nested
    @DisplayName("출전 시간과 평점 검토 정책")
    class ListingStatReviewPolicy {

        @ParameterizedTest
        @CsvSource(value = {"1,NULL", "1,7000", "3,NULL", "3,7000"}, nullValues = "NULL")
        void autoExcludesMissingMinutesButKeepsFixturesAndRawValues(int appearances, Integer rating) {
            givenStandardListing(2023, 2024);
            SeasonCompetitionStats raw = new SeasonCompetitionStats(
                    CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, appearances, appearances,
                    50, 20, rating, 2, null);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(raw));

            // 시간 결측은 득점·출전수를 계산에서 빼고 공식 일정은 분모에 남긴다.
            var preview = service.previewListing(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);
            var result = service.listPlayer(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);

            assertTrue(preview.valid());
            assertEquals(0L, snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(0, snapshotFor(2024).getAppearances());
            assertEquals(38, snapshotFor(2024).getTeamGames());
            assertEquals(preview.statReviews(), result.statReviews());
            assertEquals(1, preview.statReviews().size());
            var review = preview.statReviews().getFirst();
            assertEquals(2024, review.seasonYear());
            assertEquals(CLUB_TEAM_ID, review.teamId());
            assertEquals(DOMESTIC_LEAGUE_ID, review.leagueId());
            assertEquals(appearances, review.appearances());
            assertEquals(appearances, review.lineups());
            assertNull(review.minutes());
            assertEquals(rating, review.avgRatingMilli());
            assertNull(review.effectiveRatingMilli());
            assertEquals(ListingStatReviewReason.MISSING_MINUTES, review.reason());
            assertEquals(ListingStatReviewResolution.AUTO_EXCLUDED, review.resolution());
            assertEquals(raw, seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024).getFirst());
            assertEquals(0, preview.seasons().getFirst().appearances());
            assertEquals(38, preview.seasons().getFirst().teamGames());
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 1, 59, 60, 90, 9_000})
        void missingRatingAlwaysRequiresReviewRegardlessOfMinutes(int minutes) {
            givenStandardListing(2023, 2024);
            SeasonCompetitionStats raw = new SeasonCompetitionStats(
                    CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 3, 2, 1, 2, null, 1, minutes);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(raw));

            var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertFalse(preview.valid());
            assertNull(preview.es0BaselineMilli());
            assertNull(preview.dividendUnit());
            assertEquals(1, preview.statReviews().size());
            var review = preview.statReviews().getFirst();
            assertEquals(minutes, review.minutes());
            assertNull(review.avgRatingMilli());
            assertNull(review.effectiveRatingMilli());
            assertEquals(ListingStatReviewReason.MISSING_RATING, review.reason());
            assertEquals(ListingStatReviewResolution.REVIEW_REQUIRED, review.resolution());
            assertTrue(preview.checks().stream().anyMatch(check ->
                    check.code().equals("TEAM_GAMES_2024") && check.status() == ListingCheckStatus.PASSED));
            BusinessException exception = assertThrows(BusinessException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider));
            assertEquals(ErrorCode.LISTING_REVIEW_REQUIRED, exception.getErrorCode());
            verify(playerRepository, never()).save(any(Player.class));
            verify(teamRepository, never()).save(any(Team.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 1, 59, 60, 9000})
        void neutralRatingOnlyReplacesTheRatingComponent(int minutes) {
            givenStandardListing(2023, 2024);
            SeasonCompetitionStats raw = new SeasonCompetitionStats(
                    CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 3, 2, 1, 2, null, 1, minutes);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(raw));
            ListingRequest request = requestWithDecisions(1_000, List.of(new ListingRequest.StatDecision(
                    2024, CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, ListingStatAction.USE_NEUTRAL_RATING)));

            var preview = service.previewListing(request, seasonStatsProvider, listingDataProvider);
            var result = service.listPlayer(request, seasonStatsProvider, listingDataProvider);

            // 출전 2.5 + 골 8 + 도움 10 - 퇴장 4 = 16.5점이며 평점 항만 0이다.
            assertTrue(preview.valid());
            assertEquals(16_500L, snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(3, snapshotFor(2024).getAppearances());
            assertEquals(38, snapshotFor(2024).getTeamGames());
            assertEquals(3_303L, capturedPlayer().getEs0BaselineMilli());
            assertEquals(60L, capturedPlayer().getDividendUnit());
            assertEquals(preview.es0BaselineMilli(), capturedPlayer().getEs0BaselineMilli());
            assertEquals(preview.dividendUnit(), capturedPlayer().getDividendUnit());
            assertEquals(preview.statReviews(), result.statReviews());
            var review = result.statReviews().getFirst();
            assertNull(review.avgRatingMilli());
            assertEquals(6_500, review.effectiveRatingMilli());
            assertEquals(minutes, review.minutes());
            assertEquals(3, review.appearances());
            assertEquals(2, review.lineups());
            assertEquals(ListingStatReviewReason.MISSING_RATING, review.reason());
            assertEquals(ListingStatReviewResolution.ADMIN_NEUTRAL, review.resolution());
            assertNull(raw.avgRatingMilli());
            ArgumentCaptor<List<SeasonAdjustedScoreSummary>> summaries = ArgumentCaptor.forClass(List.class);
            verify(botSetupService).setupBots(eq(persistedPlayer), summaries.capture());
            assertEquals(preview.seasons(), summaries.getValue());
        }

        @Test
        void zeroAppearancesKeepSeasonMetadataAndGamesWithoutRatingReview() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023)).thenReturn(List.of(
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                            12, 12, 12, 0, 7_000, 0, 1080)));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2023))
                    .thenReturn(finishedFixtures(2023, 40, DOMESTIC_LEAGUE_ID));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                            0, 0, 0, 0, null, 0, 0)));

            var preview = service.previewListing(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);
            var result = service.listPlayer(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);

            assertTrue(preview.valid());
            assertTrue(preview.statReviews().isEmpty());
            assertTrue(result.statReviews().isEmpty());
            assertEquals(100L, preview.listingPricePt());
            assertEquals(900L, preview.es0BaselineMilli());
            assertEquals(222L, preview.dividendUnit());
            assertEquals(900L, capturedPlayer().getEs0BaselineMilli());
            assertEquals(222L, capturedPlayer().getDividendUnit());
            assertEquals(120_000L, snapshotFor(2023).getAdjustedScoreSumMilli());
            assertEquals(40, snapshotFor(2023).getTeamGames());
            assertEquals(12, snapshotFor(2023).getAppearances());
            assertEquals(0L, snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(38, snapshotFor(2024).getTeamGames());
            assertEquals(0, snapshotFor(2024).getAppearances());
            assertEquals(Set.of(DOMESTIC_LEAGUE_ID), preview.seasons().getFirst().competitionIds());
            verify(seasonInputRepository).saveCompetition(PLAYER_ID, 2024, DOMESTIC_LEAGUE_ID);
            ArgumentCaptor<List<SeasonAdjustedScoreSummary>> summaries = ArgumentCaptor.forClass(List.class);
            verify(botSetupService).setupBots(eq(persistedPlayer), summaries.capture());
            assertEquals(preview.seasons(), summaries.getValue());
        }

        @ParameterizedTest
        @ValueSource(strings = {"missingMinutes", "zeroAppearances", "adminExcluded"})
        void retainedDomesticLeagueMetadataSuppliesCupCoefficient(String variant) {
            givenStandardListing(2023, 2024);
            givenClassification(45L, DOMESTIC_CUP_PRIMARY);
            givenStrength(DOMESTIC_LEAGUE_ID, 1_500L);
            when(marketConfigService.getLong(DOMESTIC_CUP_PRIMARY.name())).thenReturn(800L);
            Integer minutes = variant.equals("missingMinutes") ? null : 0;
            int appearances = variant.equals("zeroAppearances") ? 0 : 1;
            SeasonCompetitionStats metadata = new SeasonCompetitionStats(
                    CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, appearances, appearances, 0, 0, null, 0, minutes);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(
                    metadata, oneGoalStat(CLUB_TEAM_ID, 45L)));
            when(listingDataProvider.fetchSeasonCalendar(2024)).thenReturn(List.of(
                    calendar(2024, DOMESTIC_LEAGUE_ID), calendar(2024, 45L)));
            List<TeamSeasonFixture> fixtures = new ArrayList<>(finishedFixtures(2024, 38, DOMESTIC_LEAGUE_ID));
            fixtures.add(fixture(90001L, "2024-09-01", 45L, "FT"));
            fixtures.add(fixture(90002L, "2024-09-02", 45L, "FT"));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024)).thenReturn(fixtures);
            ListingRequest request = variant.equals("adminExcluded")
                    ? requestWithDecisions(1_000, List.of(new ListingRequest.StatDecision(
                    2024, CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, ListingStatAction.EXCLUDE)))
                    : haalandRequest(1_000);

            var preview = service.previewListing(request, seasonStatsProvider, listingDataProvider);
            var result = service.listPlayer(request, seasonStatsProvider, listingDataProvider);

            // 컵 생산 8 × (리그 강도 1.5 × 컵 계수 0.8) + 출전 1 = 10.6점이다.
            assertTrue(preview.valid());
            assertEquals(10_600L, snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(1, snapshotFor(2024).getAppearances());
            assertEquals(variant.equals("adminExcluded") ? 2 : 40, snapshotFor(2024).getTeamGames());
            assertEquals(preview.statReviews(), result.statReviews());
            if (variant.equals("adminExcluded")) {
                var review = result.statReviews().getFirst();
                assertEquals(ListingStatReviewResolution.ADMIN_EXCLUDED, review.resolution());
                assertEquals(ListingStatReviewReason.MISSING_RATING, review.reason());
                assertNull(review.avgRatingMilli());
                assertNull(review.effectiveRatingMilli());
                assertEquals(0, review.minutes());
                assertEquals(1, review.appearances());
            }
        }

        @ParameterizedTest
        @ValueSource(strings = {"duplicate", "nonexistent", "wrongSeason", "normalRating", "autoExcluded",
                "national", "excludedCompetition", "unclassifiedCompetition", "nullAction"})
        void rejectsDecisionsOutsideUnresolvedIncludedRows(String variant) {
            givenStandardListing(2023, 2024);
            long teamId = variant.equals("national") ? 10L : CLUB_TEAM_ID;
            long leagueId = variant.equals("excludedCompetition") || variant.equals("unclassifiedCompetition")
                    ? 667L : DOMESTIC_LEAGUE_ID;
            if (variant.equals("excludedCompetition")) {
                givenClassification(leagueId, EXCLUDED_FROM_ES0);
            }
            Integer rating = variant.equals("normalRating") ? 7_000 : null;
            Integer minutes = variant.equals("autoExcluded") ? null : 90;
            SeasonCompetitionStats raw = new SeasonCompetitionStats(teamId, leagueId,
                    1, 1, 0, 0, rating, 0, minutes);
            List<SeasonCompetitionStats> stats = variant.equals("national")
                    ? List.of(tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID), raw) : List.of(raw);
            if (variant.equals("national")) {
                Team nationalTeam = team(true);
                when(teamRepository.findById(teamId)).thenReturn(Optional.of(nationalTeam));
            }
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(stats);
            var decision = new ListingRequest.StatDecision(variant.equals("wrongSeason") ? 2022 : 2024,
                    teamId, variant.equals("nonexistent") ? 999L : leagueId,
                    variant.equals("nullAction") ? null : ListingStatAction.USE_NEUTRAL_RATING);
            List<ListingRequest.StatDecision> decisions = variant.equals("duplicate")
                    ? List.of(decision, decision) : List.of(decision);
            ListingRequest request = requestWithDecisions(1_000, decisions);

            BusinessException previewException = assertThrows(BusinessException.class,
                    () -> service.previewListing(request, seasonStatsProvider, listingDataProvider));
            assertEquals(ErrorCode.INVALID_LISTING_STAT_DECISION, previewException.getErrorCode());
            BusinessException exception = assertThrows(BusinessException.class,
                    () -> service.listPlayer(request, seasonStatsProvider, listingDataProvider));
            assertEquals(ErrorCode.INVALID_LISTING_STAT_DECISION, exception.getErrorCode());
            verify(playerRepository, never()).save(any(Player.class));
            verify(teamRepository, never()).save(any(Team.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
        }

        @ParameterizedTest
        @ValueSource(strings = {"missingMinutes", "zeroAppearances"})
        void rejectsTwoSeasonsWithoutEffectiveAppearances(String variant) {
            givenStandardListing(2023, 2024);
            for (int season : List.of(2023, 2024)) {
                when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season)).thenReturn(List.of(
                        new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                                variant.equals("zeroAppearances") ? 0 : 3, 0, 0, 0,
                                null, 0, variant.equals("missingMinutes") ? null : 0)));
            }

            var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertFalse(preview.valid());
            assertNull(preview.es0BaselineMilli());
            assertNull(preview.dividendUnit());
            BusinessException exception = assertThrows(BusinessException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider));
            assertEquals(ErrorCode.LISTING_DATA_INSUFFICIENT, exception.getErrorCode());
            verify(playerRepository, never()).save(any(Player.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
        }

        @ParameterizedTest
        @ValueSource(strings = {"differentTeam", "differentSeason", "differentLeague"})
        void decisionOnlyResolvesItsSeasonTeamAndCompetitionKey(String variant) {
            givenStandardListing(2023, 2024);
            SeasonCompetitionStats selected = new SeasonCompetitionStats(
                    CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 1, 1, 0, 0, null, 0, 90);
            long otherTeamId = variant.equals("differentTeam") ? 60L : CLUB_TEAM_ID;
            long otherLeagueId = variant.equals("differentLeague") ? 45L : DOMESTIC_LEAGUE_ID;
            SeasonCompetitionStats other = new SeasonCompetitionStats(
                    otherTeamId, otherLeagueId, 1, 1, 0, 0, null, 0, 90);
            if (variant.equals("differentSeason")) {
                when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2023)).thenReturn(List.of(other));
                when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(selected));
            } else {
                when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(selected, other));
            }
            if (variant.equals("differentTeam")) {
                Team otherTeam = team(false);
                when(teamRepository.findById(otherTeamId)).thenReturn(Optional.of(otherTeam));
                when(listingDataProvider.fetchTransfers(EXTERNAL_PLAYER_ID)).thenReturn(List.of(
                        new TransferRecord(LocalDate.of(2025, 1, 1), 60L, CLUB_TEAM_ID)));
                when(listingDataProvider.fetchTeamSeasonFixtures(60L, 2024)).thenReturn(List.of(
                        fixture(6001L, "2024-09-01", DOMESTIC_LEAGUE_ID, "FT")));
            }
            if (variant.equals("differentLeague")) {
                givenClassification(otherLeagueId, DOMESTIC_CUP_PRIMARY);
                when(listingDataProvider.fetchSeasonCalendar(2024)).thenReturn(List.of(
                        calendar(2024, DOMESTIC_LEAGUE_ID), calendar(2024, otherLeagueId)));
            }
            ListingRequest request = requestWithDecisions(1_000, List.of(new ListingRequest.StatDecision(
                    2024, CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, ListingStatAction.USE_NEUTRAL_RATING)));

            var preview = service.previewListing(request, seasonStatsProvider, listingDataProvider);

            assertFalse(preview.valid());
            assertNull(preview.es0BaselineMilli());
            assertNull(preview.dividendUnit());
            assertEquals(2, preview.statReviews().size());
            assertEquals(1L, preview.statReviews().stream().filter(review ->
                    review.resolution() == ListingStatReviewResolution.ADMIN_NEUTRAL).count());
            var unresolved = preview.statReviews().stream().filter(review ->
                    review.resolution() == ListingStatReviewResolution.REVIEW_REQUIRED).findFirst().orElseThrow();
            assertEquals(variant.equals("differentSeason") ? 2023 : 2024, unresolved.seasonYear());
            assertEquals(otherTeamId, unresolved.teamId());
            assertEquals(otherLeagueId, unresolved.leagueId());
            assertNull(unresolved.avgRatingMilli());
            assertNull(unresolved.effectiveRatingMilli());
            BusinessException exception = assertThrows(BusinessException.class,
                    () -> service.listPlayer(request, seasonStatsProvider, listingDataProvider));
            assertEquals(ErrorCode.LISTING_REVIEW_REQUIRED, exception.getErrorCode());
            verify(playerRepository, never()).save(any(Player.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
        }

        @Test
        void keepsSelectedZeroSeasonInsteadOfFallingBackToOlderSeason() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasons(EXTERNAL_PLAYER_ID)).thenReturn(List.of(2022, 2023, 2024));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 3, 1, 5, 0, null, 0, null)));

            var preview = service.previewListing(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);
            service.listPlayer(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);

            assertTrue(preview.valid());
            assertEquals(List.of(2024, 2023), preview.seasons().stream()
                    .map(SeasonAdjustedScoreSummary::seasonYear).toList());
            assertEquals(0L, snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(3_000L, capturedPlayer().getEs0BaselineMilli());
            verify(seasonStatsProvider, never()).fetchSeasonStats(EXTERNAL_PLAYER_ID, 2022);
        }

        @ParameterizedTest
        @ValueSource(ints = {0, 6_000})
        void positiveAppearancesWithZeroScoresAreSufficient(int rating) {
            givenStandardListing(2023, 2024);
            for (int season : List.of(2023, 2024)) {
                when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, season)).thenReturn(List.of(
                        new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                                1, 1, 0, 0, rating, 0, 90)));
            }

            var preview = service.previewListing(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);
            service.listPlayer(haalandRequest(1_000), seasonStatsProvider, listingDataProvider);

            assertTrue(preview.valid());
            assertEquals(500L, preview.es0BaselineMilli());
            assertEquals(400L, preview.dividendUnit());
            assertEquals(0L, snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(1, snapshotFor(2024).getAppearances());
            assertTrue(preview.statReviews().isEmpty());
        }

        @Test
        void rejectsStaleDecisionWhenActualListingRefetchesAResolvedRating() {
            givenStandardListing(2023, 2024);
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                            1, 1, 1, 0, null, 0, 90)));
            ListingRequest request = requestWithDecisions(1_000, List.of(new ListingRequest.StatDecision(
                    2024, CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, ListingStatAction.USE_NEUTRAL_RATING)));
            assertTrue(service.previewListing(request, seasonStatsProvider, listingDataProvider).valid());
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID,
                            1, 1, 1, 0, 7_000, 0, 90)));

            BusinessException exception = assertThrows(BusinessException.class,
                    () -> service.listPlayer(request, seasonStatsProvider, listingDataProvider));

            assertEquals(ErrorCode.INVALID_LISTING_STAT_DECISION, exception.getErrorCode());
            verify(seasonStatsProvider, times(2)).fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024);
            verify(playerRepository, never()).save(any(Player.class));
            verify(teamRepository, never()).save(any(Team.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
        }

        @ParameterizedTest
        @ValueSource(strings = {"emptyStats", "missingGames"})
        void rejectsInsufficientSeasonDataWithoutInventingInputs(String variant) {
            givenStandardListing(2023, 2024);
            if (variant.equals("emptyStats")) {
                when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of());
            } else {
                when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024)).thenReturn(List.of());
            }

            var preview = service.previewListing(haalandRequest(), seasonStatsProvider, listingDataProvider);

            assertFalse(preview.valid());
            assertNull(preview.es0BaselineMilli());
            assertNull(preview.dividendUnit());
            BusinessException exception = assertThrows(BusinessException.class,
                    () -> service.listPlayer(haalandRequest(), seasonStatsProvider, listingDataProvider));
            assertEquals(ErrorCode.LISTING_DATA_INSUFFICIENT, exception.getErrorCode());
            verify(playerRepository, never()).save(any(Player.class));
            verify(teamRepository, never()).save(any(Team.class));
            verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
        }

        @Test
        void exclusionOnlyRemovesFixturesForTheSelectedTeamAndCompetition() {
            givenStandardListing(2023, 2024);
            Team previousTeam = team(false);
            when(teamRepository.findById(60L)).thenReturn(Optional.of(previousTeam));
            when(seasonStatsProvider.fetchSeasonStats(EXTERNAL_PLAYER_ID, 2024)).thenReturn(List.of(
                    new SeasonCompetitionStats(60L, DOMESTIC_LEAGUE_ID, 1, 1, 8, 0, null, 0, 90),
                    new SeasonCompetitionStats(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID, 1, 1, 1, 0, 7_000, 0, 90)));
            when(listingDataProvider.fetchTransfers(EXTERNAL_PLAYER_ID)).thenReturn(List.of(
                    new TransferRecord(LocalDate.of(2025, 1, 1), 60L, CLUB_TEAM_ID)));
            when(listingDataProvider.fetchTeamSeasonFixtures(60L, 2024)).thenReturn(List.of(
                    fixture(6001L, "2024-09-01", DOMESTIC_LEAGUE_ID, "FT"),
                    fixture(6002L, "2024-09-02", DOMESTIC_LEAGUE_ID, "FT")));
            when(listingDataProvider.fetchTeamSeasonFixtures(CLUB_TEAM_ID, 2024)).thenReturn(List.of(
                    fixture(5001L, "2025-02-01", DOMESTIC_LEAGUE_ID, "FT"),
                    fixture(5002L, "2025-02-02", DOMESTIC_LEAGUE_ID, "FT"),
                    fixture(5003L, "2025-02-03", DOMESTIC_LEAGUE_ID, "FT")));
            ListingRequest request = requestWithDecisions(1_000, List.of(new ListingRequest.StatDecision(
                    2024, 60L, DOMESTIC_LEAGUE_ID, ListingStatAction.EXCLUDE)));

            var preview = service.previewListing(request, seasonStatsProvider, listingDataProvider);
            var result = service.listPlayer(request, seasonStatsProvider, listingDataProvider);

            assertTrue(preview.valid());
            assertEquals(10_000L, snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(1, snapshotFor(2024).getAppearances());
            assertEquals(3, snapshotFor(2024).getTeamGames());
            assertEquals(preview.statReviews(), result.statReviews());
            assertEquals(60L, result.statReviews().getFirst().teamId());
            assertEquals(ListingStatReviewResolution.ADMIN_EXCLUDED,
                    result.statReviews().getFirst().resolution());
        }

        @ParameterizedTest
        @ValueSource(strings = {"missingMinutes", "unresolved", "neutral", "excluded"})
        void manualListingUsesTheSameStatReviewPolicy(String variant) {
            givenStandardListing(2023, 2024);
            givenClassification(45L, DOMESTIC_CUP_PRIMARY);
            Integer minutes = variant.equals("missingMinutes") ? null : 0;
            SeasonCompetitionStats raw = new SeasonCompetitionStats(
                    CLUB_TEAM_ID, 45L, 3, 2, 1, 2, null, 1, minutes);
            List<ListingRequest.StatDecision> decisions = switch (variant) {
                case "neutral" -> List.of(new ListingRequest.StatDecision(
                        2024, CLUB_TEAM_ID, 45L, ListingStatAction.USE_NEUTRAL_RATING));
                case "excluded" -> List.of(new ListingRequest.StatDecision(
                        2024, CLUB_TEAM_ID, 45L, ListingStatAction.EXCLUDE));
                default -> List.of();
            };
            ListingRequest listingRequest = requestWithDecisions(1_000, decisions);
            ManualListingRequest manualRequest = new ManualListingRequest(listingRequest,
                    List.of(new ManualListingRequest.SeasonStatsInput(2023,
                                    List.of(tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID))),
                            new ManualListingRequest.SeasonStatsInput(2024,
                                    List.of(tenPointLeagueStat(CLUB_TEAM_ID, DOMESTIC_LEAGUE_ID), raw))),
                    List.of(new TeamInfo(CLUB_TEAM_ID, "Manchester City", false)), List.of(),
                    List.of(new ManualListingRequest.SeasonCalendarInput(2023,
                                    List.of(calendar(2023, DOMESTIC_LEAGUE_ID))),
                            new ManualListingRequest.SeasonCalendarInput(2024,
                                    List.of(calendar(2024, DOMESTIC_LEAGUE_ID), calendar(2024, 45L)))));
            StringBuilder csv = new StringBuilder(
                    "teamId,seasonYear,externalFixtureId,kickoffDate,leagueId,statusShort\n");
            for (int season : List.of(2023, 2024)) {
                for (TeamSeasonFixture fixture : finishedFixtures(season, 38, DOMESTIC_LEAGUE_ID)) {
                    csv.append(CLUB_TEAM_ID).append(',').append(season).append(',')
                            .append(fixture.externalFixtureId()).append(',').append(fixture.kickoffDate())
                            .append(',').append(DOMESTIC_LEAGUE_ID).append(",FT\n");
                }
            }
            csv.append("50,2024,90001,2024-09-01,45,FT\n50,2024,90002,2024-09-02,45,FT\n");
            MockMultipartFile fixtures = new MockMultipartFile("teamSeasonFixturesCsv", "fixtures.csv",
                    "text/csv", csv.toString().getBytes(StandardCharsets.UTF_8));
            ListingService inputCapture = mock(ListingService.class);
            new ManualListingService(inputCapture).listPlayer(manualRequest, fixtures);
            ArgumentCaptor<ManualPlayerDataProvider> providerCaptor =
                    ArgumentCaptor.forClass(ManualPlayerDataProvider.class);
            verify(inputCapture).listPlayer(eq(listingRequest), providerCaptor.capture(), providerCaptor.capture());
            ManualPlayerDataProvider manualProvider = providerCaptor.getValue();

            var preview = service.previewListing(listingRequest, manualProvider, manualProvider);
            ManualListingService manualService = new ManualListingService(service);

            assertEquals("MANUAL", preview.statsProvider());
            assertNull(preview.statReviews().getFirst().avgRatingMilli());
            assertEquals(minutes, preview.statReviews().getFirst().minutes());
            if (variant.equals("unresolved")) {
                assertFalse(preview.valid());
                assertNull(preview.es0BaselineMilli());
                assertNull(preview.dividendUnit());
                assertEquals(ListingStatReviewResolution.REVIEW_REQUIRED,
                        preview.statReviews().getFirst().resolution());
                BusinessException exception = assertThrows(BusinessException.class,
                        () -> manualService.listPlayer(manualRequest, fixtures));
                assertEquals(ErrorCode.LISTING_REVIEW_REQUIRED, exception.getErrorCode());
                verify(playerRepository, never()).save(any(Player.class));
                verifyNoInteractions(accountTransactionService, botSetupService, seasonInputRepository);
                return;
            }
            var result = manualService.listPlayer(manualRequest, fixtures);
            assertTrue(preview.valid());
            assertEquals(preview.statReviews(), result.statReviews());
            assertEquals(variant.equals("neutral") ? 396_500L : 380_000L,
                    snapshotFor(2024).getAdjustedScoreSumMilli());
            assertEquals(variant.equals("neutral") ? 41 : 38, snapshotFor(2024).getAppearances());
            assertEquals(variant.equals("excluded") ? 38 : 40, snapshotFor(2024).getTeamGames());
            assertEquals("MANUAL", snapshotFor(2024).getStatsProvider());
            assertEquals(preview.es0BaselineMilli(), capturedPlayer().getEs0BaselineMilli());
            assertEquals(preview.dividendUnit(), capturedPlayer().getDividendUnit());
            assertEquals(variant.equals("neutral") ? 6_500 : null,
                    result.statReviews().getFirst().effectiveRatingMilli());
            ListingStatReviewResolution resolution = switch (variant) {
                case "neutral" -> ListingStatReviewResolution.ADMIN_NEUTRAL;
                case "excluded" -> ListingStatReviewResolution.ADMIN_EXCLUDED;
                default -> ListingStatReviewResolution.AUTO_EXCLUDED;
            };
            assertEquals(resolution, result.statReviews().getFirst().resolution());
        }
    }

    private static ListingRequest requestWithDecisions(int marketValueEurK,
                                                       List<ListingRequest.StatDecision> decisions) {
        ListingRequest request = haalandRequest(marketValueEurK);
        return new ListingRequest(request.externalPlayerId(), request.name(), request.photoUrl(),
                request.team(), request.position(), request.marketValueEurK(), request.selectedTeamId(), decisions);
    }

    private static ListingRequest haalandRequest() {
        return haalandRequest(200_000);
    }

    private static ListingRequest haalandRequest(int marketValueEurK) {
        return new ListingRequest(
                EXTERNAL_PLAYER_ID,
                "Erling Haaland",
                "https://media.api-sports.io/football/players/276.png",
                "Manchester City",
                "FW",
                marketValueEurK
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
