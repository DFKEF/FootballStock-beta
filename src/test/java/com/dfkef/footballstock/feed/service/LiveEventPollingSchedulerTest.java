package com.dfkef.footballstock.feed.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

class LiveEventPollingSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");

    /** 설정 주기 5분과 같은 프로덕션 대기 구간 — 폴링 대상 조회 인자를 맞추기 위해 둔다. */
    private static final Duration POLLING_LEAD_TIME = Duration.ofMinutes(5);

    /** FT 경로는 빈 스탯을 허용하지 않으므로 최종 스탯 라인이 한 줄은 있어야 한다. */
    private static final StatLine STAT_LINE =
            new StatLine(306L, 50L, 90, 1, 0, 7_400, 0, MatchSide.HOME);

    private FixtureRepository fixtureRepository;
    private ApiFootballFixtureProvider fixtureProvider;
    private ApiFootballMatchStatProvider matchStatProvider;
    private ApiFootballEventProvider eventProvider;
    private EventIngestService eventIngestService;
    private StatIngestService statIngestService;
    private BotContextFactory botContextFactory;
    private APIbasedSyncService apiBasedSyncService;
    private FeedAdminAlertService feedAdminAlertService;
    private ApplicationEventPublisher eventPublisher;
    private TransactionTemplate transactionTemplate;
    private LiveEventPollingScheduler scheduler;

    /* 같은 /fixtures 응답에서 함께 넘어오는 두 배열 — 그대로 전달되는지 확인하려고 따로 둔다. */
    private JsonNode eventListNode;
    private JsonNode playerStatListNode;

    @BeforeEach
    void setUp() {
        fixtureRepository = mock(FixtureRepository.class);
        fixtureProvider = mock(ApiFootballFixtureProvider.class);
        matchStatProvider = mock(ApiFootballMatchStatProvider.class);
        eventProvider = mock(ApiFootballEventProvider.class);
        eventIngestService = mock(EventIngestService.class);
        statIngestService = mock(StatIngestService.class);
        botContextFactory = mock(BotContextFactory.class);
        apiBasedSyncService = mock(APIbasedSyncService.class);
        feedAdminAlertService = mock(FeedAdminAlertService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        transactionTemplate = mock(TransactionTemplate.class);
        eventListNode = mock(JsonNode.class);
        playerStatListNode = mock(JsonNode.class);

        // 경기 하나의 처리를 그 자리에서 실행해, 트랜잭션 경계 밖의 후처리까지 이어서 관찰한다.
        when(transactionTemplate.execute(any())).thenAnswer(invocation -> {
            TransactionCallback<?> callback = invocation.getArgument(0);
            return callback.doInTransaction(mock(TransactionStatus.class));
        });

        // 관리자 설정 주기 5분을 킥오프 전 대기 구간으로도 쓰게 한다.
        MarketConfigService marketConfigService = mock(MarketConfigService.class);
        when(marketConfigService.getLong("live_polling_interval_millis")).thenReturn(300_000L);

        scheduler = new LiveEventPollingScheduler(
                fixtureRepository,
                fixtureProvider,
                matchStatProvider,
                eventProvider,
                eventIngestService,
                statIngestService,
                botContextFactory,
                apiBasedSyncService,
                feedAdminAlertService,
                eventPublisher,
                transactionTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC),
                marketConfigService
        );
        scheduler.initialize();
    }

    @Test
    @DisplayName("라이브 스탯 수집이 실패해도 같은 경기의 이벤트 폴링은 계속한다")
    void continuesEventPollingWhenStatsFail() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.LIVE));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenThrow(new IllegalStateException("stats unavailable"));

        scheduler.pollLiveFixtures();

        verify(eventProvider).ingestSnapshot(1L, eventListNode);
    }

    @Test
    @DisplayName("한 경기의 이벤트 폴링 실패가 다음 경기 수집을 막지 않는다")
    void isolatesFixturePollingFailures() {
        Fixture first = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        Fixture second = pollingCandidate(2L, "1002", FixtureStatus.LIVE);
        stubPollingCandidates(first, second);
        stubSnapshots(
                snapshot("1001", FixtureStatus.LIVE),
                snapshot("1002", FixtureStatus.LIVE));
        when(matchStatProvider.normalize(any(Fixture.class), any())).thenReturn(List.of());
        doThrow(new IllegalStateException("first fixture failed"))
                .when(eventProvider).ingestSnapshot(1L, eventListNode);

        scheduler.pollLiveFixtures();

        verify(eventProvider).ingestSnapshot(1L, eventListNode);
        verify(matchStatProvider).normalize(second, playerStatListNode);
        verify(eventProvider).ingestSnapshot(2L, eventListNode);
    }

    @Test
    @DisplayName("예정 경기의 API 상태가 LIVE면 내부 경기를 라이브로 전환한다")
    void marksScheduledFixtureLive() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.LIVE));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(STAT_LINE));

        scheduler.pollLiveFixtures();

        InOrder order = inOrder(
                fixtureProvider, fixture, fixtureRepository, matchStatProvider, eventProvider);
        order.verify(fixtureProvider).fetchByIds(List.of("1001"));
        order.verify(fixture).markLive();
        order.verify(fixtureRepository).save(fixture);
        order.verify(matchStatProvider).normalize(fixture, playerStatListNode);
        order.verify(eventProvider).ingestSnapshot(1L, eventListNode);
    }

    @Test
    @DisplayName("FT를 감지하면 마지막 스탯을 저장하고 종료 뒤 지연 정리 대상으로 표시한다")
    void performsFinalDiffAndMarksFixtureClosingOnFullTime() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(STAT_LINE));

        scheduler.pollLiveFixtures();

        InOrder order = inOrder(
                matchStatProvider, statIngestService, eventProvider,
                eventIngestService, botContextFactory);
        order.verify(matchStatProvider).normalize(fixture, playerStatListNode);
        order.verify(statIngestService).ingest(1L, List.of(STAT_LINE));
        order.verify(eventProvider).ingestSnapshot(1L, eventListNode);
        order.verify(eventIngestService).onFullTime(1L);
        order.verify(botContextFactory).markFixtureClosing(1L, NOW);
    }

    @Test
    @DisplayName("취소·연기된 경기는 VOID로 전환하고 자동 배당 경로에 진입하지 않는다")
    void voidFixtureSkipsAutomaticPayoutPath() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.VOID));

        scheduler.pollLiveFixtures();

        verify(fixture).markVoid();
        verify(fixtureRepository).save(fixture);
        verify(botContextFactory).clearFixture(1L);
        verify(matchStatProvider, never()).normalize(any(Fixture.class), any());
        verify(eventProvider, never()).ingestSnapshot(anyLong(), any());
        verify(eventIngestService, never()).onFullTime(1L);
    }

    @Test
    @DisplayName("FT 트랜잭션이 실패하면 커밋 후 평점 정리를 예약하지 않는다")
    void doesNotMarkFixtureClosingWhenFullTimeFails() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(STAT_LINE));
        doThrow(new IllegalStateException("full time failed"))
                .when(eventIngestService).onFullTime(1L);

        scheduler.pollLiveFixtures();

        verify(botContextFactory, never()).markFixtureClosing(1L, NOW);
    }

    @Test
    @DisplayName("FT 필수 스탯이 비어 있으면 이벤트·종료·배당 준비를 시작하지 않는다")
    void emptyFinalStatsDoNotFinishFixture() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(matchStatProvider.normalize(fixture, playerStatListNode)).thenReturn(List.of());

        scheduler.pollLiveFixtures();

        verify(statIngestService, never()).ingest(anyLong(), any());
        verify(eventProvider, never()).ingestSnapshot(anyLong(), any());
        verify(eventIngestService, never()).onFullTime(anyLong());
        verify(botContextFactory, never()).markFixtureClosing(anyLong(), any());
    }

    @Test
    @DisplayName("FT 스탯 저장이 실패하면 이벤트·종료·배당 준비를 시작하지 않는다")
    void statSaveFailureDoesNotFinishFixture() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(STAT_LINE));
        doThrow(new IllegalStateException("stat save failed"))
                .when(statIngestService).ingest(1L, List.of(STAT_LINE));

        scheduler.pollLiveFixtures();

        verify(eventProvider, never()).ingestSnapshot(anyLong(), any());
        verify(eventIngestService, never()).onFullTime(anyLong());
        verify(botContextFactory, never()).markFixtureClosing(anyLong(), any());
    }

    @Test
    @DisplayName("FT 스탯 저장이 롤백되면 봇에게만 평점 관측을 남기지 않는다")
    void statSaveFailureDoesNotPublishRatingToBot() {
        // Given: FT 응답의 평점 정규화는 성공하지만 DB 저장이 실패한다.
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(STAT_LINE));
        doThrow(new IllegalStateException("stat save failed"))
                .when(statIngestService).ingest(1L, List.of(STAT_LINE));

        // When: 실제 FT 폴링 경로가 저장을 시도한다.
        scheduler.pollLiveFixtures();

        // Then: 커밋되지 않은 평점이 봇 메모리에만 앞서 공개되면 안 된다.
        verify(botContextFactory, never()).updateRating(
                anyLong(), anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("경기 API 조회 오류는 종료 처리나 배당 준비를 만들지 않는다")
    void fixtureApiFailureDoesNotFinishFixture() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        when(fixtureProvider.fetchByIds(List.of("1001")))
                .thenThrow(new IllegalStateException("fixture API failed"));

        assertThrows(IllegalStateException.class, scheduler::pollLiveFixtures);

        verify(matchStatProvider, never()).normalize(any(Fixture.class), any());
        verify(eventProvider, never()).ingestSnapshot(anyLong(), any());
        verify(eventIngestService, never()).onFullTime(anyLong());
    }

    @Test
    @DisplayName("odds가 없는 예정 경기는 API가 LIVE여도 상태·평점·이벤트를 반영하지 않는다")
    void keepsScheduledFixtureWithoutOddsOutOfLiveProcessing() {
        Fixture fixture = pollingCandidateWithoutOdds(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.LIVE));

        scheduler.pollLiveFixtures();

        verify(fixture, never()).markLive();
        verify(matchStatProvider, never()).normalize(any(Fixture.class), any());
        verify(eventProvider, never()).ingestSnapshot(anyLong(), any());
        verify(apiBasedSyncService, never()).fetchAndSnapshotOdds(anyLong());
    }

    @Test
    @DisplayName("odds가 없는 경기의 FT 재조회가 성공하면 마지막 데이터와 보유량을 확정한다")
    void finishesFixtureWhenFullTimeOddsRecoverySucceeds() {
        Fixture fixture = pollingCandidateWithoutOdds(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(apiBasedSyncService.fetchAndSnapshotOdds(1L))
                .thenReturn(APIbasedSyncService.OddsFetchResult.RECEIVED);
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(STAT_LINE));

        scheduler.pollLiveFixtures();

        verify(statIngestService).ingest(1L, List.of(STAT_LINE));
        verify(eventProvider).ingestSnapshot(1L, eventListNode);
        verify(eventIngestService).onFullTime(1L);
        verify(botContextFactory).markFixtureClosing(1L, NOW);
    }

    @Test
    @DisplayName("FT까지 모든 공급자에 odds가 없어도 VOID로 닫지 않고 종료 처리한 뒤 알린다")
    void finishesFixtureWithoutOddsWhenFullTimeOddsAreUnavailable() {
        Fixture fixture = pollingCandidateWithoutOdds(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(apiBasedSyncService.fetchAndSnapshotOdds(1L))
                .thenReturn(APIbasedSyncService.OddsFetchResult.ALL_EMPTY);
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(STAT_LINE));

        scheduler.pollLiveFixtures();

        verify(fixture, never()).markVoid();
        verify(feedAdminAlertService).alert(any(String.class), any(Object[].class));
        verify(eventIngestService).onFullTime(1L);
        verify(botContextFactory).markFixtureClosing(1L, NOW);
        verify(botContextFactory, never()).clearFixture(anyLong());
    }

    @Test
    @DisplayName("FT odds 조회가 실패하면 경기 상태를 확정하지 않고 다음 폴링을 기다린다")
    void retriesLaterWhenFullTimeOddsLookupFails() {
        Fixture fixture = pollingCandidateWithoutOdds(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.FINISHED));
        when(apiBasedSyncService.fetchAndSnapshotOdds(1L))
                .thenReturn(APIbasedSyncService.OddsFetchResult.ERROR);

        scheduler.pollLiveFixtures();

        verify(fixture, never()).markVoid();
        verify(eventIngestService, never()).onFullTime(anyLong());
        verify(botContextFactory, never()).markFixtureClosing(anyLong(), any());
    }

    @Test
    @DisplayName("API 경기 번호와 폴링 시각으로 만든 평점 ID를 봇에게 전달한다")
    void forwardsGeneratedRatingSnapshotId() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.LIVE));
        when(matchStatProvider.normalize(fixture, playerStatListNode)).thenReturn(List.of(STAT_LINE));

        scheduler.pollLiveFixtures();

        verify(botContextFactory).updateRating(
                1L, 306L, 50L, 7_400, "API_FOOTBALL|1001|" + NOW.toEpochMilli(), NOW);
        verify(eventProvider).ingestSnapshot(1L, eventListNode);
    }

    @Test
    @DisplayName("0분·0점인 미출전 선수는 봇 평점 판단에 공급하지 않는다")
    void excludesZeroMinuteZeroRatingFromBotRating() {
        // Given: 경기 응답에 0분·0점인 미출전 선수 행이 들어 있다.
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        StatLine absentPlayer = new StatLine(
                306L, 50L, 0, 0, 0, 0, 0, MatchSide.HOME);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.LIVE));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(absentPlayer));

        // When: 실제 라이브 폴링 경로가 같은 응답의 스탯을 처리한다.
        scheduler.pollLiveFixtures();

        // Then: 미출전 0점은 봇의 평점 관측으로 전달하지 않는다.
        verify(botContextFactory, never()).updateRating(
                anyLong(), anyLong(), anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("출전 시간이 있는 실제 0점은 봇 평점 판단에 공급한다")
    void suppliesPlayedZeroRatingToBot() {
        // Given: 2분 출전했고 실제 평점이 0점인 선수 행이 있다.
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        StatLine playedZeroRating = new StatLine(
                306L, 50L, 2, 0, 0, 0, 0, MatchSide.HOME);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.LIVE));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(playedZeroRating));

        // When: 실제 라이브 폴링 경로가 평점을 처리한다.
        scheduler.pollLiveFixtures();

        // Then: 출전한 선수의 0점은 유효한 관측값으로 전달한다.
        verify(botContextFactory).updateRating(
                1L, 306L, 50L, 0,
                "API_FOOTBALL|1001|" + NOW.toEpochMilli(), NOW);
    }

    @Test
    @DisplayName("미출전 평점을 제외해도 같은 응답의 이벤트는 처리한다")
    void keepsEventsWhenAbsentRatingIsExcluded() {
        // Given: 미출전 0점과 이벤트가 같은 경기 응답에 들어 있다.
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        StatLine absentPlayer = new StatLine(
                306L, 50L, 0, 0, 0, 0, 0, MatchSide.HOME);
        stubPollingCandidates(fixture);
        stubSnapshots(snapshot("1001", FixtureStatus.LIVE));
        when(matchStatProvider.normalize(fixture, playerStatListNode))
                .thenReturn(List.of(absentPlayer));

        // When: 실제 라이브 폴링 경로가 통합 응답을 처리한다.
        scheduler.pollLiveFixtures();

        // Then: 평점 제외 여부와 무관하게 이벤트 배열은 공통 처리 경로에 전달한다.
        verify(eventProvider).ingestSnapshot(1L, eventListNode);
    }

    @Test
    @DisplayName("폴링 주기가 1분 미만이면 킥오프까지 1분 미만 남은 경기부터 폴링한다")
    void usesOneMinuteLeadTimeWhenPollingIntervalIsShorterThanOneMinute() {
        MarketConfigService marketConfigService = mock(MarketConfigService.class);
        when(marketConfigService.getLong("live_polling_interval_millis")).thenReturn(30_000L);
        LiveEventPollingScheduler shortIntervalScheduler = new LiveEventPollingScheduler(
                fixtureRepository,
                fixtureProvider,
                matchStatProvider,
                eventProvider,
                eventIngestService,
                statIngestService,
                botContextFactory,
                apiBasedSyncService,
                feedAdminAlertService,
                eventPublisher,
                transactionTemplate,
                Clock.fixed(NOW, ZoneOffset.UTC),
                marketConfigService
        );
        shortIntervalScheduler.initialize();

        shortIntervalScheduler.pollLiveFixtures();

        verify(fixtureRepository).findPollingCandidates(
                "API_FOOTBALL", FixtureStatus.SCHEDULED, FixtureStatus.LIVE,
                NOW.plus(Duration.ofMinutes(1)));
    }

    /** 폴링 대상으로 조회되고 잠금까지 되는 경기 하나를 만든다. */
    private Fixture pollingCandidate(long fixtureId, String externalFixtureId, FixtureStatus status) {
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(fixtureId);
        when(fixture.getExternalFixtureId()).thenReturn(externalFixtureId);
        when(fixture.getProvider()).thenReturn("API_FOOTBALL");
        when(fixture.getStatus()).thenReturn(status);
        when(fixture.getKickoffAt()).thenReturn(NOW.minusSeconds(60));
        when(fixture.getOddsSnapshottedAt()).thenReturn(NOW.minusSeconds(120));
        return fixture;
    }

    private Fixture pollingCandidateWithoutOdds(
            long fixtureId,
            String externalFixtureId,
            FixtureStatus status
    ) {
        Fixture fixture = pollingCandidate(fixtureId, externalFixtureId, status);
        when(fixture.getOddsSnapshottedAt()).thenReturn(null);
        return fixture;
    }

    private void stubPollingCandidates(Fixture... fixtureArray) {
        when(fixtureRepository.findPollingCandidates(
                "API_FOOTBALL",
                FixtureStatus.SCHEDULED,
                FixtureStatus.LIVE,
                NOW.plus(POLLING_LEAD_TIME)
        )).thenReturn(List.of(fixtureArray));

        for (Fixture fixture : fixtureArray) {
            when(fixtureRepository.findWithLockById(fixture.getId()))
                    .thenReturn(Optional.of(fixture));
        }
    }

    /** 통합 /fixtures 응답을 외부 경기 번호로 찾을 수 있게 묶어 준다. */
    private void stubSnapshots(FixtureSnapshot... snapshotArray) {
        List<String> externalFixtureIdList = java.util.Arrays.stream(snapshotArray)
                .map(FixtureSnapshot::externalFixtureId)
                .toList();
        Map<String, FixtureSnapshot> snapshotMap = java.util.Arrays.stream(snapshotArray)
                .collect(java.util.stream.Collectors.toMap(
                        FixtureSnapshot::externalFixtureId, snapshot -> snapshot));

        when(fixtureProvider.fetchByIds(externalFixtureIdList)).thenReturn(snapshotMap);
    }

    /** 상태만 바꿔 가며 쓰는 API 경기 응답 한 건. */
    private FixtureSnapshot snapshot(String externalFixtureId, FixtureStatus status) {
        return new FixtureSnapshot(
                externalFixtureId,
                39L, "Premier League",
                50L, "Manchester City",
                42L, "Arsenal",
                NOW.minusSeconds(60),
                status,
                eventListNode,
                playerStatListNode
        );
    }
}
