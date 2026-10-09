package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest.PlayerSelection;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.feed.event.FixtureScheduleChangedEvent;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.dto.ListingData.CurrentClubSnapshot;
import com.dfkef.footballstock.feed.provider.FixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.Team;
import com.dfkef.footballstock.player.repository.TeamRepository;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.service.CurrentClubSelector;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class APIbasedSyncServiceTest {

    @Test
    void suppliesExistingClubAndRoundSquadCacheToCommonSelection() {
        trackedPlayerWithClub(49L);
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(),
                any(), org.mockito.ArgumentMatchers.eq(49L)))
                .thenReturn(new TeamCandidate(49L, "Chelsea", "Player", "Attacker", null));

        service.syncUpcoming();

        verify(listingDataProvider).fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(),
                any(), org.mockito.ArgumentMatchers.eq(49L));
    }

    @Test
    void preservesAdministratorChangeMadeWhileClubWasBeingFetched() {
        Player player = trackedPlayerWithClub(6L);
        java.util.concurrent.atomic.AtomicLong currentTeamId = new java.util.concurrent.atomic.AtomicLong(6L);
        when(player.getExternalTeamId()).thenAnswer(invocation -> currentTeamId.get());
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(player));
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(), any(), any()))
                .thenAnswer(invocation -> {
                    currentTeamId.set(50L);
                    return new TeamCandidate(49L, "Chelsea", "Player", "Attacker", null);
                });

        service.syncUpcoming();

        assertEquals(50L, player.getExternalTeamId());
        verify(player, never()).updateCurrentProfile(anyLong(), any(), any(), any());
        verify(fixtureProvider, never()).fetchUpcomingByTeam(anyLong(), any(), any());
        verify(fixtureRosterService, never()).replaceRoster(anyLong(), any());
    }

    @Test
    void retriesTeamLeagueStorageFailureWithoutChangingProfileOrRoster() {
        Player player = trackedPlayerWithClub(6L);
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(), any(), any()))
                .thenReturn(new TeamCandidate(49L, "Chelsea", "Player", "Attacker", null));
        when(listingDataProvider.resolveCurrentLeagueId(org.mockito.ArgumentMatchers.eq(49L), any(), any()))
                .thenReturn(39L);
        when(teamRepository.findById(49L)).thenThrow(new IllegalStateException("team storage unavailable"));

        service.syncUpcoming();
        service.retryPendingPlayers();

        verify(teamRepository, times(2)).findById(49L);
        verify(player, never()).updateCurrentProfile(anyLong(), any(), any(), any());
        verify(fixtureProvider, never()).fetchUpcomingByTeam(anyLong(), any(), any());
        verify(fixtureRosterService, never()).replaceRoster(anyLong(), any());
    }

    @Test
    void unconfirmedLeagueDoesNotClearPreviouslyStoredLeague() {
        Team club = Team.builder().apiFootballTeamId(50L).name("Manchester City").national(false).build();
        club.updateCurrentLeague(39L);
        club.updateCurrentLeague(null);
        assertEquals(39L, club.getCurrentLeagueId());
    }

    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");

    private FixtureRepository fixtureRepository;
    private FixtureSaveService fixtureSaveService;
    private PlayerRepository playerRepository;
    private TeamRepository teamRepository;
    private CompetitionClassificationRepository competitionClassificationRepository;
    private FixtureRosterService fixtureRosterService;
    private ApiFootballFixtureProvider fixtureProvider;
    private ApiFootballListingDataProvider listingDataProvider;
    private FixtureOddsProvider oddsProvider;
    private FeedAdminAlertService adminAlertService;
    private ApplicationEventPublisher eventPublisher;
    private TransactionTemplate transactionTemplate;
    private APIbasedSyncService service;
    private CurrentClubSnapshot currentClubSnapshot;

    @BeforeEach
    void setUp() {
        fixtureRepository = mock(FixtureRepository.class);
        fixtureSaveService = mock(FixtureSaveService.class);
        playerRepository = mock(PlayerRepository.class);
        teamRepository = mock(TeamRepository.class);
        competitionClassificationRepository = mock(CompetitionClassificationRepository.class);
        fixtureRosterService = mock(FixtureRosterService.class);
        fixtureProvider = mock(ApiFootballFixtureProvider.class);
        listingDataProvider = mock(ApiFootballListingDataProvider.class);
        currentClubSnapshot = new CurrentClubSnapshot(LocalDate.of(2026, 7, 24), Map.of(39L, 3));
        when(listingDataProvider.loadCurrentClubSnapshot()).thenReturn(currentClubSnapshot);
        // 기존 공급자 mock에는 참가 리그 자료가 없으므로 미확인으로 둔다.
        when(listingDataProvider.resolveCurrentLeagueId(anyLong(), any(), any())).thenReturn(null);
        oddsProvider = mock(FixtureOddsProvider.class);
        adminAlertService = mock(FeedAdminAlertService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        transactionTemplate = mock(TransactionTemplate.class);
        when(fixtureRepository.save(any(Fixture.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        doAnswer(invocation -> {
            java.util.function.Consumer<TransactionStatus> callback = invocation.getArgument(0);
            callback.accept(mock(TransactionStatus.class));
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });

        service = new APIbasedSyncService(
                fixtureRepository,
                fixtureSaveService,
                playerRepository,
                teamRepository,
                competitionClassificationRepository,
                fixtureRosterService,
                fixtureProvider,
                listingDataProvider,
                List.of(oddsProvider),
                adminAlertService,
                eventPublisher,
                transactionTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    @DisplayName("상장 추적 선수의 팀만 UTC 오늘부터 7일 범위로 조회하고 지원 대회 경기만 저장한다")
    void syncsSevenDaySupportedFixturesForTrackedPlayerTeams() {
        // Given: 외부 번호가 있는 추적 선수와 지원 대회 한 개가 있다.
        Player trackedPlayer = mock(Player.class);
        Player playerWithoutExternalId = mock(Player.class);
        CompetitionClassification classification = mock(CompetitionClassification.class);
        LocalDate from = LocalDate.of(2026, 9, 8);
        LocalDate to = LocalDate.of(2026, 9, 15);
        FixtureSnapshot supportedFixture = snapshot(
                "1208037", NOW.plusSeconds(3_600), FixtureStatus.SCHEDULED);
        FixtureSnapshot unsupportedFixture = new FixtureSnapshot(
                "2208037", 2L, "UEFA Champions League",
                50L, "Manchester City", 85L, "Paris Saint-Germain",
                NOW.plusSeconds(7_200), FixtureStatus.SCHEDULED,
                mock(tools.jackson.databind.JsonNode.class),
                mock(tools.jackson.databind.JsonNode.class));
        Fixture savedFixture = fixture(7L, "1208037", FixtureStatus.SCHEDULED, false);

        when(trackedPlayer.getId()).thenReturn(11L);
        when(trackedPlayer.getExternalPlayerId()).thenReturn(276L);
        when(trackedPlayer.getExternalTeamId()).thenReturn(50L);
        when(playerWithoutExternalId.getId()).thenReturn(12L);
        when(playerWithoutExternalId.getExternalPlayerId()).thenReturn(null);
        when(classification.getApiFootballLeagueId()).thenReturn(39L);
        when(playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(
                List.of(com.dfkef.footballstock.player.domain.PlayerStatus.LISTED,
                        com.dfkef.footballstock.player.domain.PlayerStatus.SUSPENDED)))
                .thenReturn(List.of(trackedPlayer, playerWithoutExternalId));
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(trackedPlayer));
        when(competitionClassificationRepository.findAll()).thenReturn(List.of(classification));
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(276L), any(), any(), any(), any())).thenReturn(
                new com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate(
                        50L, "Manchester City", "Player", "MF", null));
        when(fixtureProvider.fetchUpcomingByTeam(50L, from, to))
                .thenReturn(List.of(supportedFixture, unsupportedFixture));
        when(fixtureRepository.findByProviderAndStatusOrderByKickoffAtAscIdAsc(
                "API_FOOTBALL", FixtureStatus.SCHEDULED)).thenReturn(List.of());
        when(fixtureRepository.findByExternalFixtureId("1208037")).thenReturn(Optional.empty());
        when(fixtureSaveService.register(
                org.mockito.ArgumentMatchers.eq("API_FOOTBALL"),
                any(FixtureDraft.class),
                org.mockito.ArgumentMatchers.eq(supportedFixture.kickoffAt()),
                org.mockito.ArgumentMatchers.eq(Optional.empty()),
                isNull()))
                .thenReturn(savedFixture);

        // When: 자정 일정 동기화와 같은 공개 동작을 실행한다.
        int changedFixtureCount = service.syncUpcoming();

        // Then: 정확한 7일 범위와 추적 팀만 조회하고 지원 대회 경기 한 건만 저장한다.
        assertEquals(1, changedFixtureCount);
        verify(listingDataProvider).fetchCurrentClub(org.mockito.ArgumentMatchers.eq(276L),
                org.mockito.ArgumentMatchers.same(currentClubSnapshot), any(), any(), any());
        verify(fixtureProvider).fetchUpcomingByTeam(50L, from, to);
        ArgumentCaptor<FixtureDraft> draftCaptor = ArgumentCaptor.forClass(FixtureDraft.class);
        verify(fixtureSaveService).register(
                org.mockito.ArgumentMatchers.eq("API_FOOTBALL"),
                draftCaptor.capture(),
                org.mockito.ArgumentMatchers.eq(supportedFixture.kickoffAt()),
                org.mockito.ArgumentMatchers.eq(Optional.empty()),
                isNull());
        assertEquals("1208037", draftCaptor.getValue().externalFixtureId());
    }

    @Test
    @DisplayName("반복 일정 조회에서 기존 경기의 변경된 대진 정보와 킥오프를 갱신한다")
    void updatesChangedFixtureInformationOnRepeatedSync() {
        // Given: 같은 외부 경기 번호가 이전 정보로 이미 저장돼 있다.
        Player trackedPlayer = mock(Player.class);
        CompetitionClassification classification = mock(CompetitionClassification.class);
        LocalDate from = LocalDate.of(2026, 9, 8);
        LocalDate to = LocalDate.of(2026, 9, 15);
        Instant changedKickoffAt = NOW.plusSeconds(7_200);
        Fixture existingFixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId("1208037")
                .externalCompetitionId(39L)
                .competition("Old Competition")
                .homeExternalTeamId(50L)
                .homeTeam("Old Home")
                .awayExternalTeamId(42L)
                .awayTeam("Old Away")
                .kickoffAt(NOW.plusSeconds(3_600))
                .status(FixtureStatus.SCHEDULED)
                .build();
        ReflectionTestUtils.setField(existingFixture, "id", 7L);
        FixtureSnapshot changedSnapshot = new FixtureSnapshot(
                "1208037", 39L, "Premier League",
                50L, "Manchester City", 42L, "Arsenal",
                changedKickoffAt, FixtureStatus.SCHEDULED,
                mock(tools.jackson.databind.JsonNode.class),
                mock(tools.jackson.databind.JsonNode.class));

        when(trackedPlayer.getId()).thenReturn(11L);
        when(trackedPlayer.getExternalPlayerId()).thenReturn(276L);
        when(trackedPlayer.getExternalTeamId()).thenReturn(50L);
        when(playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(any()))
                .thenReturn(List.of(trackedPlayer));
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(trackedPlayer));
        when(classification.getApiFootballLeagueId()).thenReturn(39L);
        when(competitionClassificationRepository.findAll()).thenReturn(List.of(classification));
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(276L), any(), any(), any(), any())).thenReturn(
                new com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate(
                        50L, "Manchester City", "Player", "MF", null));
        when(fixtureProvider.fetchUpcomingByTeam(50L, from, to))
                .thenReturn(List.of(changedSnapshot));
        when(fixtureRepository.findByProviderAndStatusOrderByKickoffAtAscIdAsc(
                "API_FOOTBALL", FixtureStatus.SCHEDULED)).thenReturn(List.of());
        when(fixtureRepository.findByExternalFixtureId("1208037"))
                .thenReturn(Optional.of(existingFixture));
        when(fixtureRepository.findWithLockById(7L)).thenReturn(Optional.of(existingFixture));

        // When: 같은 경기 번호를 다시 동기화한다.
        int changedFixtureCount = service.syncUpcoming();

        // Then: 새 행을 만들지 않고 기존 경기 정보가 최신 응답으로 바뀐다.
        assertEquals(1, changedFixtureCount);
        assertEquals("Premier League", existingFixture.getCompetition());
        assertEquals("Manchester City", existingFixture.getHomeTeam());
        assertEquals("Arsenal", existingFixture.getAwayTeam());
        assertEquals(changedKickoffAt, existingFixture.getKickoffAt());
        verify(fixtureSaveService, never()).register(
                any(), any(), any(),
                org.mockito.ArgumentMatchers.<Optional<com.dfkef.footballstock.feed.provider.dto.OddsQuote>>any(),
                any());
    }

    @Test
    @DisplayName("같은 일정을 반복 조회해도 외부 경기 번호가 같은 경기 행을 중복 저장하지 않는다")
    void doesNotDuplicateFixtureOnRepeatedSync() {
        // Given: 한 추적 선수 팀에서 같은 지원 경기 응답이 반복된다.
        Player trackedPlayer = mock(Player.class);
        CompetitionClassification classification = mock(CompetitionClassification.class);
        LocalDate from = LocalDate.of(2026, 9, 8);
        LocalDate to = LocalDate.of(2026, 9, 15);
        FixtureSnapshot snapshot = snapshot(
                "1208037", NOW.plusSeconds(3_600), FixtureStatus.SCHEDULED);
        Fixture savedFixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId("1208037")
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(50L)
                .homeTeam("Manchester City")
                .awayExternalTeamId(42L)
                .awayTeam("Arsenal")
                .kickoffAt(snapshot.kickoffAt())
                .status(FixtureStatus.SCHEDULED)
                .build();
        ReflectionTestUtils.setField(savedFixture, "id", 7L);

        when(trackedPlayer.getId()).thenReturn(11L);
        when(trackedPlayer.getExternalPlayerId()).thenReturn(276L);
        when(trackedPlayer.getExternalTeamId()).thenReturn(50L);
        when(playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(any()))
                .thenReturn(List.of(trackedPlayer));
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(trackedPlayer));
        when(classification.getApiFootballLeagueId()).thenReturn(39L);
        when(competitionClassificationRepository.findAll()).thenReturn(List.of(classification));
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(276L), any(), any(), any(), any())).thenReturn(
                new com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate(
                        50L, "Manchester City", "Player", "MF", null));
        when(fixtureProvider.fetchUpcomingByTeam(50L, from, to)).thenReturn(List.of(snapshot));
        when(fixtureRepository.findByProviderAndStatusOrderByKickoffAtAscIdAsc(
                "API_FOOTBALL", FixtureStatus.SCHEDULED)).thenReturn(List.of());
        when(fixtureRepository.findByExternalFixtureId("1208037"))
                .thenReturn(Optional.empty(), Optional.of(savedFixture));
        when(fixtureRepository.findWithLockById(7L)).thenReturn(Optional.of(savedFixture));
        when(fixtureSaveService.register(
                org.mockito.ArgumentMatchers.eq("API_FOOTBALL"),
                any(FixtureDraft.class),
                org.mockito.ArgumentMatchers.eq(snapshot.kickoffAt()),
                org.mockito.ArgumentMatchers.eq(Optional.empty()),
                isNull()))
                .thenReturn(savedFixture);

        // When: 같은 일정을 두 회차 연속 동기화한다.
        int firstChangedCount = service.syncUpcoming();
        int secondChangedCount = service.syncUpcoming();

        // Then: 첫 회차만 생성으로 집계하고 저장 경로도 한 번만 호출한다.
        assertEquals(1, firstChangedCount);
        assertEquals(0, secondChangedCount);
        verify(fixtureSaveService).register(
                org.mockito.ArgumentMatchers.eq("API_FOOTBALL"),
                any(FixtureDraft.class),
                org.mockito.ArgumentMatchers.eq(snapshot.kickoffAt()),
                org.mockito.ArgumentMatchers.eq(Optional.empty()),
                isNull());
    }

    @Test
    @DisplayName("일정 재조회 응답이 예정 상태여도 기존 LIVE 경기 상태를 초기화하지 않는다")
    void doesNotResetExistingLiveFixtureStatus() {
        // Given: 로컬에서는 이미 LIVE인 경기가 일정 API에는 SCHEDULED로 응답된다.
        Player trackedPlayer = mock(Player.class);
        CompetitionClassification classification = mock(CompetitionClassification.class);
        LocalDate from = LocalDate.of(2026, 9, 8);
        LocalDate to = LocalDate.of(2026, 9, 15);
        FixtureSnapshot scheduledSnapshot = snapshot(
                "1208037", NOW.plusSeconds(3_600), FixtureStatus.SCHEDULED);
        Fixture liveFixture = Fixture.builder()
                .provider("API_FOOTBALL")
                .externalFixtureId("1208037")
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(50L)
                .homeTeam("Manchester City")
                .awayExternalTeamId(42L)
                .awayTeam("Arsenal")
                .kickoffAt(scheduledSnapshot.kickoffAt())
                .status(FixtureStatus.LIVE)
                .build();
        ReflectionTestUtils.setField(liveFixture, "id", 7L);

        when(trackedPlayer.getId()).thenReturn(11L);
        when(trackedPlayer.getExternalPlayerId()).thenReturn(276L);
        when(trackedPlayer.getExternalTeamId()).thenReturn(50L);
        when(playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(any()))
                .thenReturn(List.of(trackedPlayer));
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(trackedPlayer));
        when(classification.getApiFootballLeagueId()).thenReturn(39L);
        when(competitionClassificationRepository.findAll()).thenReturn(List.of(classification));
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(276L), any(), any(), any(), any())).thenReturn(
                new com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate(
                        50L, "Manchester City", "Player", "MF", null));
        when(fixtureProvider.fetchUpcomingByTeam(50L, from, to))
                .thenReturn(List.of(scheduledSnapshot));
        when(fixtureRepository.findByProviderAndStatusOrderByKickoffAtAscIdAsc(
                "API_FOOTBALL", FixtureStatus.SCHEDULED)).thenReturn(List.of());
        when(fixtureRepository.findByExternalFixtureId("1208037"))
                .thenReturn(Optional.of(liveFixture));
        when(fixtureRepository.findWithLockById(7L)).thenReturn(Optional.of(liveFixture));

        // When: 일일 일정 동기화를 다시 실행한다.
        service.syncUpcoming();

        // Then: 이미 진행 중인 로컬 상태는 그대로 유지한다.
        assertEquals(FixtureStatus.LIVE, liveFixture.getStatus());
    }

    @Test
    @DisplayName("향후 일정 동기화는 매일 UTC 0시에 실행한다")
    void schedulesUpcomingSyncAtUtcMidnight() throws NoSuchMethodException {
        // Given: 운영 일정 동기화 진입점의 스케줄 선언을 읽는다.
        Scheduled scheduled = APIbasedSyncService.class
                .getMethod("syncUpcomingAtMidnight")
                .getAnnotation(Scheduled.class);

        // When/Then: 매일 0시 cron과 명시된 UTC 시간대가 함께 고정돼 있다.
        assertEquals("0 0 0 * * *", scheduled.cron());
        assertEquals("UTC", scheduled.zone());
    }

    @Test
    @DisplayName("API 경기는 odds 없이 예정 상태로 저장하고 커밋 후 예약할 이벤트를 발행한다")
    void registersApiFixtureForPreflight() {
        FixtureDraft draft = fixtureDraft(NOW.plusSeconds(3_600));
        Fixture savedFixture = mock(Fixture.class);
        when(savedFixture.getId()).thenReturn(7L);
        when(savedFixture.getKickoffAt()).thenReturn(draft.kickoffAt());
        when(fixtureSaveService.register(
                "API_FOOTBALL", draft, draft.kickoffAt(), Optional.empty(), null))
                .thenReturn(savedFixture);

        long fixtureId = service.registerFixture(draft);

        assertEquals(7L, fixtureId);
        verify(fixtureSaveService).register(
                "API_FOOTBALL", draft, draft.kickoffAt(), Optional.empty(), null);
        ArgumentCaptor<FixtureScheduleChangedEvent> eventCaptor =
                ArgumentCaptor.forClass(FixtureScheduleChangedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertEquals(7L, eventCaptor.getValue().fixtureId());
        assertEquals(draft.kickoffAt(), eventCaptor.getValue().kickoffAt());
    }

    @Test
    @DisplayName("과거 API 경기는 저장과 예약 이벤트 발행 전에 거부한다")
    void rejectsPastApiFixtureBeforeSideEffects() {
        FixtureDraft draft = fixtureDraft(NOW);

        org.junit.jupiter.api.Assertions.assertThrows(
                com.dfkef.footballstock.global.error.BusinessException.class,
                () -> service.registerFixture(draft));

        verify(fixtureSaveService, never()).register(
                any(), any(), any(), any(), isNull());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    @DisplayName("이미 시작하거나 끝난 API 경기라도 공식 정보와 수동 명단을 예정 상태 등록 경로에 함께 넘긴다")
    void registersLateFixtureWithManualRosterForPolling() {
        String externalFixtureId = "1208038";
        FixtureSnapshot snapshot = snapshot(
                externalFixtureId, NOW.minusSeconds(3_600), FixtureStatus.FINISHED);
        ApiFootballFixtureRegisterRequest request = new ApiFootballFixtureRegisterRequest(
                externalFixtureId,
                List.of(
                        new PlayerSelection(276L, MatchSide.HOME),
                        new PlayerSelection(307L, MatchSide.AWAY)));
        Fixture savedFixture = fixture(8L, externalFixtureId, FixtureStatus.SCHEDULED, true);
        when(fixtureRepository.findByExternalFixtureId(externalFixtureId)).thenReturn(Optional.empty());
        when(fixtureProvider.fetchByIds(List.of(externalFixtureId)))
                .thenReturn(Map.of(externalFixtureId, snapshot));
        when(fixtureSaveService.register(
                org.mockito.ArgumentMatchers.eq("API_FOOTBALL"),
                any(FixtureDraft.class),
                org.mockito.ArgumentMatchers.eq(snapshot.kickoffAt()),
                org.mockito.ArgumentMatchers.eq(Optional.empty()),
                isNull()))
                .thenReturn(savedFixture);

        long fixtureId = service.registerFixture(request);

        assertEquals(8L, fixtureId);
        ArgumentCaptor<FixtureDraft> draftCaptor = ArgumentCaptor.forClass(FixtureDraft.class);
        verify(fixtureSaveService).register(
                org.mockito.ArgumentMatchers.eq("API_FOOTBALL"),
                draftCaptor.capture(),
                org.mockito.ArgumentMatchers.eq(snapshot.kickoffAt()),
                org.mockito.ArgumentMatchers.eq(Optional.empty()),
                isNull());
        assertEquals(snapshot.kickoffAt(), draftCaptor.getValue().kickoffAt());

        ArgumentCaptor<List<RosterEntry>> rosterCaptor = ArgumentCaptor.captor();
        verify(fixtureRosterService).registerManual(org.mockito.ArgumentMatchers.eq(8L), rosterCaptor.capture());
        assertEquals(List.of(
                new RosterEntry(276L, 50L, MatchSide.HOME),
                new RosterEntry(307L, 42L, MatchSide.AWAY)), rosterCaptor.getValue());
    }

    @Test
    @DisplayName("수동 확정 명단은 자동 동기화와 경기 전 재확인이 돌아도 교체하거나 경기를 삭제하지 않는다")
    void preservesManualRosterAcrossAutomaticSyncAndPreflight() {
        Fixture fixture = fixture(7L, "1208037", FixtureStatus.SCHEDULED, true);
        FixtureListedPlayer listedPlayer = mock(FixtureListedPlayer.class);
        Player player = mock(Player.class);
        CompetitionClassification classification = mock(CompetitionClassification.class);
        FixtureSnapshot snapshot = snapshot(
                "1208037", NOW.plusSeconds(3_600), FixtureStatus.SCHEDULED);

        when(listedPlayer.getPlayerId()).thenReturn(11L);
        when(player.getId()).thenReturn(11L);
        when(player.getExternalPlayerId()).thenReturn(276L);
        when(player.getExternalTeamId()).thenReturn(50L);
        when(classification.getApiFootballLeagueId()).thenReturn(39L);
        when(fixtureRepository.findById(7L)).thenReturn(Optional.of(fixture));
        when(fixtureRepository.findWithLockById(7L)).thenReturn(Optional.of(fixture));
        when(fixtureRepository.findByExternalFixtureId("1208037")).thenReturn(Optional.of(fixture));
        when(fixtureRepository.findByProviderAndStatusOrderByKickoffAtAscIdAsc(
                "API_FOOTBALL", FixtureStatus.SCHEDULED)).thenReturn(List.of(fixture));
        when(fixtureRosterService.findRoster(7L)).thenReturn(List.of(listedPlayer));
        when(playerRepository.findAllById(List.of(11L))).thenReturn(List.of(player));
        when(playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(any()))
                .thenReturn(List.of(player));
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(player));
        when(competitionClassificationRepository.findAll()).thenReturn(List.of(classification));
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(276L), any(), any(), any(), any())).thenReturn(
                new com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate(
                        50L, "Manchester City", "Player", "FW", null));
        when(fixtureProvider.fetchUpcomingByTeam(
                org.mockito.ArgumentMatchers.eq(50L), any(), any()))
                .thenReturn(List.of(snapshot));

        service.syncUpcoming();
        service.recheckFixture(7L);

        verify(fixtureRepository, never()).delete(fixture);
        verify(fixtureRosterService, never()).replaceRoster(
                org.mockito.ArgumentMatchers.eq(7L), any());
        verify(fixtureRepository, atLeastOnce()).save(fixture);
    }

    @Test
    @DisplayName("지원 경기가 없는 주에도 잘못 저장된 국가대표 소속을 확인된 클럽으로 갱신한다")
    void repairsNationalTeamWithoutUpcomingFixtures() {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(11L);
        when(player.getExternalPlayerId()).thenReturn(425733L);
        when(player.getExternalTeamId()).thenReturn(6L);
        when(playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(any()))
                .thenReturn(List.of(player));
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(player));
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(), any(), any())).thenReturn(
                new com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate(
                        49L, "Chelsea", "Estevao", "Attacker", null));

        assertEquals(0, service.syncUpcoming());

        verify(player).updateCurrentProfile(49L, "Chelsea", "Attacker", null);
        verify(fixtureSaveService, never()).register(any(), any(), any(), any(), any());
        verify(fixtureProvider, never()).fetchUpcomingByTeam(org.mockito.ArgumentMatchers.eq(6L), any(), any());
    }

    @ParameterizedTest
    @CsvSource({"0,6", "2,6", "-1,6", "1,49"})
    @DisplayName("소속 후보가 없거나 모호하거나 조회에 실패하면 프로필과 기존 명단을 지키고 재시도한다")
    void preservesProfileAndRosterWhenClubCannotBeConfirmed(int clubCount, long storedTeamId) {
        Player player = trackedPlayerWithClub(storedTeamId);
        String reason = clubCount < 0 ? "team lookup failed" : clubCount == 0 ? "no supported club"
                : clubCount == 1 ? "club relationship unconfirmed" : "ambiguous club";
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(), any(), any()))
                .thenThrow(new IllegalStateException(reason));

        service.syncUpcoming();
        service.retryPendingPlayers();

        verify(listingDataProvider, times(2)).fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(), any(), any());
        verify(player, never()).updateCurrentProfile(anyLong(), any(), any(), any());
        verify(fixtureProvider, never()).fetchUpcomingByTeam(anyLong(), any(), any());
        verify(fixtureRosterService, never()).replaceRoster(anyLong(), any());
        verify(fixtureRepository, never()).delete(any());
    }

    @Test
    @DisplayName("기존 소속이 후보에 남아 있어도 공통 판정이 확인한 다른 클럽으로 갱신한다")
    void usesConfirmedClubInsteadOfStoredCandidate() {
        Player player = trackedPlayerWithClub(49L);
        TeamCandidate selected = new TeamCandidate(50L, "Manchester City", "Player", "Midfielder", "confirmed.png");
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(), any(), any()))
                .thenReturn(selected);

        service.syncUpcoming();

        verify(player).updateCurrentProfile(50L, "Manchester City", "Midfielder", "confirmed.png");
        verify(fixtureProvider).fetchUpcomingByTeam(50L, LocalDate.of(2026, 9, 8), LocalDate.of(2026, 9, 15));
        verify(fixtureProvider, never()).fetchUpcomingByTeam(org.mockito.ArgumentMatchers.eq(49L), any(), any());
    }

    @Test
    @DisplayName("지원 자료 준비 실패는 기존 프로필·명단을 보존하고 다음 회차에 다시 확인한다")
    void retriesWithoutWritesWhenClubCatalogIsUnavailable() {
        Player player = trackedPlayerWithClub(6L);
        when(listingDataProvider.loadCurrentClubSnapshot()).thenThrow(new IllegalStateException("catalog missing"));

        service.syncUpcoming();
        service.retryPendingPlayers();

        verify(player, never()).updateCurrentProfile(anyLong(), any(), any(), any());
        verify(fixtureRosterService, never()).replaceRoster(anyLong(), any());
        verify(fixtureRepository, never()).delete(any());
        verify(listingDataProvider, times(2)).loadCurrentClubSnapshot();
    }

    @Test
    @DisplayName("일정 조회 실패는 확인된 클럽 갱신과 구분하고 기존 경기를 보존한 채 재시도한다")
    void preservesFixturesAndRetriesAfterScheduleFailure() {
        Player player = trackedPlayerWithClub(6L);
        when(listingDataProvider.fetchCurrentClub(org.mockito.ArgumentMatchers.eq(425733L), any(), any(), any(), any())).thenReturn(
                new TeamCandidate(49L, "Chelsea", "Player", "Attacker", null));
        when(fixtureProvider.fetchUpcomingByTeam(org.mockito.ArgumentMatchers.eq(49L), any(), any()))
                .thenThrow(new IllegalStateException("fixtures unavailable"));

        service.syncUpcoming();
        service.retryPendingPlayers();

        verify(player, times(2)).updateCurrentProfile(49L, "Chelsea", "Attacker", null);
        verify(fixtureProvider, times(2)).fetchUpcomingByTeam(49L, LocalDate.of(2026, 9, 8), LocalDate.of(2026, 9, 15));
        verify(fixtureRosterService, never()).replaceRoster(anyLong(), any());
        verify(fixtureRepository, never()).delete(any());
    }

    @Test
    @DisplayName("실제 공급자의 같은 판정으로 프로필·자정·기동 동기화가 클럽을 고르고 국가대표를 복구한다")
    void connectsProfileAndSynchronizationThroughCurrentClubSelection() {
        // Given: 국가대표로 저장된 선수의 후보에는 국가대표·클럽·유스 팀이 함께 있다.
        Player player = trackedPlayerWithClub(6L);
        Team club = Team.builder().apiFootballTeamId(40L).name("Liverpool").national(false).build();
        when(teamRepository.findById(40L)).thenReturn(Optional.of(club));
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder)
                .ignoreExpectOrder(true).build();
        RestClient client = builder.build();
        CompetitionClassification classification = mock(CompetitionClassification.class);
        when(classification.getApiFootballLeagueId()).thenReturn(39L);
        when(classification.getCompetitionType()).thenReturn(CompetitionType.DOMESTIC_LEAGUE);
        when(competitionClassificationRepository.findAll()).thenReturn(List.of(classification));
        LeagueStrengthSnapshotRepository strengthRepository = mock(LeagueStrengthSnapshotRepository.class);
        LocalDate sourceAsOfDate = LocalDate.of(2026, 7, 24);
        LeagueStrengthSnapshot strength = mock(LeagueStrengthSnapshot.class);
        when(strength.getLeagueId()).thenReturn(39L);
        when(strength.getLeagueRank()).thenReturn(3);
        when(strengthRepository.findLatestSourceAsOfDate("OPTA"))
                .thenReturn(Optional.of(sourceAsOfDate));
        when(strengthRepository.findAllBySourceAndSourceAsOfDate("OPTA", sourceAsOfDate))
                .thenReturn(List.of(strength));
        ApiFootballListingDataProvider realProvider = new ApiFootballListingDataProvider(
                client, new ApiFootballFixtureProvider(client), competitionClassificationRepository,
                strengthRepository, new CurrentClubSelector(), Clock.fixed(NOW, ZoneOffset.UTC));
        ReflectionTestUtils.setField(service, "listingDataProvider", realProvider);
        expectClubResponse(server, "/players/seasons?player=425733", 1,
                "{\"errors\":[],\"response\":[2025]}");
        expectClubResponse(server, "/players?id=425733&season=2025", 1, """
                {"errors":[],"response":[{
                  "player":{"firstname":"Test","lastname":"Player","name":"T. Player","photo":"profile.png"},
                  "statistics":[{"team":{"id":6,"name":"Brazil"},"games":{"position":"Attacker"}}]
                }]}
                """);
        expectClubResponse(server, "/players/squads?player=425733", 3, """
                {"errors":[],"response":[
                  {"team":{"id":6,"name":"Brazil"},"players":[{"id":425733,"name":"Player","position":"Attacker"}]},
                  {"team":{"id":40,"name":"Liverpool"},"players":[{"id":425733,"name":"Player","position":"Attacker","photo":"club.png"}]},
                  {"team":{"id":7909,"name":"Liverpool U19"},"players":[{"id":425733,"name":"Player","position":"Attacker"}]}
                ]}
                """);
        expectClubResponse(server, "/teams?id=6", 3,
                "{\"errors\":[],\"response\":[{\"team\":{\"id\":6,\"name\":\"Brazil\",\"national\":true}}]}");
        expectClubResponse(server, "/teams?id=40", 3,
                "{\"errors\":[],\"response\":[{\"team\":{\"id\":40,\"name\":\"Liverpool\",\"national\":false}}]}");
        expectClubResponse(server, "/teams?id=7909", 3,
                "{\"errors\":[],\"response\":[{\"team\":{\"id\":7909,\"name\":\"Liverpool U19\",\"national\":false}}]}");
        // 실제 API 측정값이 아니라 current=true 계약을 확인하는 합성 자료다.
        expectClubResponse(server, "/leagues?team=40&current=true", 3,
                "{\"errors\":[],\"response\":[{\"league\":{\"id\":39},\"seasons\":[{\"year\":2026,\"current\":true}]}]}");
        expectClubResponse(server, "/leagues?team=7909&current=true", 3,
                "{\"errors\":[],\"response\":[{\"league\":{\"id\":14},\"seasons\":[{\"year\":2026,\"current\":true}]}]}");

        // When: 프로필 조회 후 자정과 기동 경로가 각각 새 판정 자료로 동기화한다.
        PlayerListingInfo profile = realProvider.fetchPlayerListingInfo(425733L);
        service.syncUpcomingAtMidnight();
        service.syncUpcomingOnApplicationReady();

        // Then: 향후 경기가 없어도 같은 클럽을 고르고 국가대표·유스의 일정은 조회하지 않는다.
        assertEquals(40L, profile.externalTeamId());
        assertEquals("Liverpool", profile.team());
        assertEquals(39L, club.getCurrentLeagueId());
        assertEquals("Test Player", profile.name());
        verify(player, times(2)).updateCurrentProfile(40L, "Liverpool", "Attacker", "club.png");
        verify(fixtureProvider, times(2)).fetchUpcomingByTeam(
                40L, LocalDate.of(2026, 9, 8), LocalDate.of(2026, 9, 15));
        verify(fixtureProvider, never()).fetchUpcomingByTeam(org.mockito.ArgumentMatchers.eq(6L), any(), any());
        verify(fixtureProvider, never()).fetchUpcomingByTeam(org.mockito.ArgumentMatchers.eq(7909L), any(), any());
        verify(fixtureSaveService, never()).register(any(), any(), any(), any(), any());
        verify(strengthRepository, times(3)).findLatestSourceAsOfDate("OPTA");
        server.verify();
    }

    private void expectClubResponse(MockRestServiceServer server, String url, int count, String body) {
        server.expect(ExpectedCount.times(count),
                        org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(url))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.method(
                        org.springframework.http.HttpMethod.GET))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        body, MediaType.APPLICATION_JSON));
    }

    private Player trackedPlayerWithClub(long teamId) {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(11L);
        when(player.getExternalPlayerId()).thenReturn(425733L);
        when(player.getExternalTeamId()).thenReturn(teamId);
        when(playerRepository.findByStatusInOrderByExternalPlayerIdAscIdAsc(any())).thenReturn(List.of(player));
        when(playerRepository.findWithLockById(11L)).thenReturn(Optional.of(player));
        when(playerRepository.findAllById(List.of(11L))).thenReturn(List.of(player));
        return player;
    }

    private FixtureDraft fixtureDraft(Instant kickoffAt) {
        return new FixtureDraft(
                "1208037",
                "Premier League",
                "Manchester City",
                "Arsenal",
                kickoffAt,
                39L,
                50L,
                42L);
    }

    private Fixture fixture(
            long id,
            String externalFixtureId,
            FixtureStatus status,
            boolean manualRosterConfirmed
    ) {
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(id);
        when(fixture.getProvider()).thenReturn("API_FOOTBALL");
        when(fixture.getExternalFixtureId()).thenReturn(externalFixtureId);
        when(fixture.getStatus()).thenReturn(status);
        when(fixture.getKickoffAt()).thenReturn(NOW.plusSeconds(3_600));
        when(fixture.getHomeExternalTeamId()).thenReturn(50L);
        when(fixture.getAwayExternalTeamId()).thenReturn(42L);
        when(fixture.getOddsSnapshottedAt()).thenReturn(NOW.minusSeconds(60));
        when(fixture.isManualRosterConfirmed()).thenReturn(manualRosterConfirmed);
        return fixture;
    }

    private FixtureSnapshot snapshot(
            String externalFixtureId,
            Instant kickoffAt,
            FixtureStatus status
    ) {
        return new FixtureSnapshot(
                externalFixtureId,
                39L,
                "Premier League",
                50L,
                "Manchester City",
                42L,
                "Arsenal",
                kickoffAt,
                status,
                mock(tools.jackson.databind.JsonNode.class),
                mock(tools.jackson.databind.JsonNode.class));
    }
}
