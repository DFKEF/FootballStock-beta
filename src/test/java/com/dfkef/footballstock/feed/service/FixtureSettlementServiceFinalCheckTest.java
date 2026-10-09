package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.service.DividendService;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballRequestLimitException;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureListedPlayerRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * {@link FixtureSettlementService#finalCheck} — 정산 직전 마지막 확인 스펙 (System Structure §5.7).
 */
class FixtureSettlementServiceFinalCheckTest {

    private static final long MANUAL_FIXTURE_ID = 1L;
    private static final long API_FIXTURE_ID = 2L;
    private static final String API_EXTERNAL_ID = "1208037";

    private FixtureRepository fixtureRepository;
    private FixtureListedPlayerRepository fixtureListedPlayerRepository;
    private PlayerRepository playerRepository;
    private ApiFootballFixtureProvider fixtureProvider;
    private ApiFootballMatchStatProvider matchStatProvider;
    private ApiFootballEventProvider eventProvider;
    private StatIngestService statIngestService;
    private APIbasedSyncService apiBasedSyncService;
    private FeedAdminAlertService adminAlertService;
    private FixtureSettlementService service;

    private Fixture manualFixture;
    private Fixture apiFixture;
    private JsonNode eventListNode;
    private JsonNode playerStatListNode;

    @BeforeEach
    void setUp() {
        fixtureRepository = mock(FixtureRepository.class);
        fixtureListedPlayerRepository = mock(FixtureListedPlayerRepository.class);
        playerRepository = mock(PlayerRepository.class);
        fixtureProvider = mock(ApiFootballFixtureProvider.class);
        matchStatProvider = mock(ApiFootballMatchStatProvider.class);
        eventProvider = mock(ApiFootballEventProvider.class);
        statIngestService = mock(StatIngestService.class);
        apiBasedSyncService = mock(APIbasedSyncService.class);
        adminAlertService = mock(FeedAdminAlertService.class);
        TransactionTemplate transactionTemplate = new TransactionTemplate() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                return action.doInTransaction(mock(TransactionStatus.class));
            }
        };
        eventListNode = mock(JsonNode.class);
        playerStatListNode = mock(JsonNode.class);

        service = new FixtureSettlementService(
                fixtureRepository,
                fixtureListedPlayerRepository,
                playerRepository,
                mock(PlayerMatchStatRepository.class),
                mock(DividendService.class),
                mock(MarketConfigService.class),
                fixtureProvider,
                matchStatProvider,
                eventProvider,
                statIngestService,
                apiBasedSyncService,
                adminAlertService,
                transactionTemplate,
                org.mockito.Mockito.mock(com.dfkef.footballstock.user.service.NotificationService.class),
                Clock.systemUTC()
        );

        manualFixture = fixture(MANUAL_FIXTURE_ID, "MANUAL", "SYN-1");
        apiFixture = fixture(API_FIXTURE_ID, "API_FOOTBALL", API_EXTERNAL_ID);
        when(fixtureRepository.findAllById(List.of(MANUAL_FIXTURE_ID, API_FIXTURE_ID)))
                .thenReturn(List.of(manualFixture, apiFixture));
        when(fixtureRepository.findAllById(List.of(API_FIXTURE_ID)))
                .thenReturn(List.of(apiFixture));
        when(fixtureRepository.findWithLockById(API_FIXTURE_ID))
                .thenReturn(java.util.Optional.of(apiFixture));
    }

    @Test
    @DisplayName("수기 경기는 API를 부르지 않고 바로 정산 가능으로 돌려준다")
    void manualFixtureSkipsFinalCheck() {
        when(fixtureRepository.findAllById(List.of(MANUAL_FIXTURE_ID))).thenReturn(List.of(manualFixture));

        Set<Long> result = service.finalCheck(List.of(MANUAL_FIXTURE_ID));

        assertEquals(Set.of(MANUAL_FIXTURE_ID), result);
        verify(fixtureProvider, never()).fetchByIds(any());
    }

    @Test
    @DisplayName("한도 정지 중이면 fetchByIds를 부르지 않고 API 경기는 결과에서 빠진다")
    void requestLimitPausedSkipsApiFixtures() {
        when(apiBasedSyncService.isRequestLimitPaused()).thenReturn(true);

        Set<Long> result = service.finalCheck(List.of(MANUAL_FIXTURE_ID, API_FIXTURE_ID));

        assertEquals(Set.of(MANUAL_FIXTURE_ID), result);
        verify(fixtureProvider, never()).fetchByIds(any());
    }

    @Test
    @DisplayName("정상 FT 응답에 명단 선수 한 명의 기록이 없어도 받은 스탯을 저장으로 넘기고 정산 가능으로 돌려준다")
    void normalFinalResponseWithAbsentPlayerRemainsSettleable() {
        FixtureListedPlayer first = FixtureListedPlayer.builder()
                .fixtureId(API_FIXTURE_ID).playerId(7L)
                .teamSide(MatchSide.HOME).externalTeamId(50L).build();
        FixtureListedPlayer missing = FixtureListedPlayer.builder()
                .fixtureId(API_FIXTURE_ID).playerId(8L)
                .teamSide(MatchSide.AWAY).externalTeamId(51L).build();
        com.dfkef.footballstock.player.domain.Player firstPlayer = mock(
                com.dfkef.footballstock.player.domain.Player.class);
        com.dfkef.footballstock.player.domain.Player absentPlayer = mock(
                com.dfkef.footballstock.player.domain.Player.class);
        when(fixtureListedPlayerRepository.findByFixtureIdOrderByPlayerIdAsc(API_FIXTURE_ID))
                .thenReturn(List.of(first, missing));
        when(firstPlayer.getExternalPlayerId()).thenReturn(276L);
        when(absentPlayer.getExternalPlayerId()).thenReturn(277L);
        when(playerRepository.findAllById(List.of(7L, 8L)))
                .thenReturn(List.of(firstPlayer, absentPlayer));
        when(fixtureProvider.fetchByIds(List.of(API_EXTERNAL_ID)))
                .thenReturn(Map.of(API_EXTERNAL_ID, snapshot(FixtureStatus.FINISHED)));
        List<StatLine> receivedStatLineList = List.of(new StatLine(
                276L, 50L, 90, 1, 0, 7_500, 0, MatchSide.HOME));
        when(matchStatProvider.normalize(apiFixture, playerStatListNode))
                .thenReturn(receivedStatLineList);

        Set<Long> result = service.finalCheck(List.of(API_FIXTURE_ID));

        assertEquals(Set.of(API_FIXTURE_ID), result);
        verify(statIngestService).ingest(API_FIXTURE_ID, receivedStatLineList);
        verify(eventProvider).ingestSnapshot(API_FIXTURE_ID, eventListNode);
    }

    @Test
    @DisplayName("응답 status가 LIVE면 저장 없이 어드민 알림 한 번, 정산하지 않는다")
    void liveResponseAlertsAndSkips() {
        when(fixtureProvider.fetchByIds(List.of(API_EXTERNAL_ID)))
                .thenReturn(Map.of(API_EXTERNAL_ID, snapshot(FixtureStatus.LIVE)));

        Set<Long> result = service.finalCheck(List.of(API_FIXTURE_ID));

        assertEquals(Set.of(), result);
        verify(adminAlertService, times(1)).alert(anyString(), any(Object[].class));
        verify(statIngestService, never()).ingest(anyLong(), any());
        verify(eventProvider, never()).ingestSnapshot(anyLong(), any());
    }

    @Test
    @DisplayName("normalize가 빈 목록이면 저장 없이 실패한다")
    void emptyStatsSavesNothing() {
        when(fixtureProvider.fetchByIds(List.of(API_EXTERNAL_ID)))
                .thenReturn(Map.of(API_EXTERNAL_ID, snapshot(FixtureStatus.FINISHED)));
        when(matchStatProvider.normalize(apiFixture, playerStatListNode)).thenReturn(List.of());

        Set<Long> result = service.finalCheck(List.of(API_FIXTURE_ID));

        assertEquals(Set.of(), result);
        verify(statIngestService, never()).ingest(anyLong(), any());
        verify(eventProvider, never()).ingestSnapshot(anyLong(), any());
    }

    @Test
    @DisplayName("정상 응답이면 ingest 다음 ingestSnapshot 순서로 덮고 정산 가능으로 돌려준다")
    void finishedResponseOverwritesAndReturnsFixture() {
        List<StatLine> statLineList = List.of(
                new StatLine(276L, 50L, 90, 1, 0, 7_500, 0, MatchSide.HOME));
        when(fixtureProvider.fetchByIds(List.of(API_EXTERNAL_ID)))
                .thenReturn(Map.of(API_EXTERNAL_ID, snapshot(FixtureStatus.FINISHED)));
        when(matchStatProvider.normalize(apiFixture, playerStatListNode)).thenReturn(statLineList);

        Set<Long> result = service.finalCheck(List.of(API_FIXTURE_ID));

        assertEquals(Set.of(API_FIXTURE_ID), result);
        InOrder inOrder = inOrder(statIngestService, eventProvider);
        inOrder.verify(statIngestService).ingest(API_FIXTURE_ID, statLineList);
        inOrder.verify(eventProvider).ingestSnapshot(API_FIXTURE_ID, eventListNode);
    }

    @Test
    @DisplayName("fetchByIds가 요청 한도 예외를 던지면 pauseForRequestLimit 한 번, API 경기는 결과에서 빠진다")
    void requestLimitExceptionPausesAndSkips() {
        ApiFootballRequestLimitException exception = new ApiFootballRequestLimitException("limit");
        when(fixtureProvider.fetchByIds(List.of(API_EXTERNAL_ID))).thenThrow(exception);

        Set<Long> result = service.finalCheck(List.of(MANUAL_FIXTURE_ID, API_FIXTURE_ID));

        assertEquals(Set.of(MANUAL_FIXTURE_ID), result);
        verify(apiBasedSyncService, times(1)).pauseForRequestLimit(exception);
        verify(statIngestService, never()).ingest(anyLong(), any());
    }

    private static Fixture fixture(long id, String provider, String externalFixtureId) {
        Fixture fixture = Fixture.builder()
                .provider(provider)
                .externalFixtureId(externalFixtureId)
                .externalCompetitionId(39L)
                .competition("Premier League")
                .homeExternalTeamId(50L)
                .homeTeam("Manchester City")
                .awayExternalTeamId(57L)
                .awayTeam("Ipswich Town")
                .kickoffAt(Instant.parse("2024-08-24T14:00:00Z"))
                .status(FixtureStatus.FINISHED)
                .build();
        // 정산 직전 확인이 보류로 빼지 않도록 odds가 동결된 경기로 만든다.
        fixture.snapshotOdds(2_000L, 3_500L, 4_000L, 1_000L, 1_000L, provider,
                Instant.parse("2024-08-24T13:00:00Z"));
        ReflectionTestUtils.setField(fixture, "id", id);
        return fixture;
    }

    private FixtureSnapshot snapshot(FixtureStatus status) {
        return new FixtureSnapshot(
                API_EXTERNAL_ID, 39L, "Premier League",
                50L, "Manchester City", 57L, "Ipswich Town",
                Instant.parse("2024-08-24T14:00:00Z"), status,
                eventListNode, playerStatListNode);
    }
}
