package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import com.dfkef.footballstock.feed.provider.FixtureOddsProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.player.domain.CompetitionClassification;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.CompetitionClassificationRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

class APIbasedSyncServiceTest {

    private static final Instant NOW = Instant.parse("2026-09-08T12:00:00Z");

    private FixtureRepository fixtureRepository;
    private FixtureSaveService fixtureSaveService;
    private PlayerRepository playerRepository;
    private CompetitionClassificationRepository competitionClassificationRepository;
    private FixtureRosterService fixtureRosterService;
    private ApiFootballFixtureProvider fixtureProvider;
    private FixtureOddsProvider oddsProvider;
    private FeedAdminAlertService adminAlertService;
    private ApplicationEventPublisher eventPublisher;
    private TransactionTemplate transactionTemplate;
    private APIbasedSyncService service;

    @BeforeEach
    void setUp() {
        fixtureRepository = mock(FixtureRepository.class);
        fixtureSaveService = mock(FixtureSaveService.class);
        playerRepository = mock(PlayerRepository.class);
        competitionClassificationRepository = mock(CompetitionClassificationRepository.class);
        fixtureRosterService = mock(FixtureRosterService.class);
        fixtureProvider = mock(ApiFootballFixtureProvider.class);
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
                competitionClassificationRepository,
                fixtureRosterService,
                fixtureProvider,
                List.of(oddsProvider),
                adminAlertService,
                eventPublisher,
                transactionTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC));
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
        when(playerRepository.findById(11L)).thenReturn(Optional.of(player));
        when(competitionClassificationRepository.findAll()).thenReturn(List.of(classification));
        when(fixtureProvider.fetchCandidateTeams(276L)).thenReturn(List.of(
                new com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate(
                        50L, "Manchester City", "Player", "FW", null)));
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
