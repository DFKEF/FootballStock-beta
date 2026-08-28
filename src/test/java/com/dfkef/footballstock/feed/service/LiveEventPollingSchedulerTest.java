package com.dfkef.footballstock.feed.service;

import static org.mockito.ArgumentMatchers.any;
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
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureStatusProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class LiveEventPollingSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-08-13T12:00:00Z");

    private FixtureRepository fixtureRepository;
    private ApiFootballFixtureStatusProvider fixtureStatusProvider;
    private ApiFootballMatchStatProvider matchStatProvider;
    private ApiFootballEventProvider eventProvider;
    private EventIngestService eventIngestService;
    private StatIngestService statIngestService;
    private BotContextFactory botContextFactory;
    private LiveEventPollingScheduler scheduler;

    @BeforeEach
    void setUp() {
        fixtureRepository = mock(FixtureRepository.class);
        fixtureStatusProvider = mock(ApiFootballFixtureStatusProvider.class);
        matchStatProvider = mock(ApiFootballMatchStatProvider.class);
        eventProvider = mock(ApiFootballEventProvider.class);
        eventIngestService = mock(EventIngestService.class);
        statIngestService = mock(StatIngestService.class);
        botContextFactory = mock(BotContextFactory.class);
        scheduler = new LiveEventPollingScheduler(
                fixtureRepository,
                fixtureStatusProvider,
                matchStatProvider,
                eventProvider,
                eventIngestService,
                statIngestService,
                botContextFactory,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    @Test
    @DisplayName("라이브 스탯 수집이 실패해도 같은 경기의 이벤트 폴링은 계속한다")
    void continuesEventPollingWhenStatsFail() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        when(fixtureStatusProvider.fetchStatuses(List.of("1001")))
                .thenReturn(Map.of("1001", FixtureStatus.LIVE));
        when(matchStatProvider.fetchLiveStats(fixture))
                .thenThrow(new IllegalStateException("stats unavailable"));

        scheduler.pollLiveFixtures();

        verify(eventProvider).pollFixture(1L);
    }

    @Test
    @DisplayName("한 경기의 이벤트 폴링 실패가 다음 경기 수집을 막지 않는다")
    void isolatesFixturePollingFailures() {
        Fixture first = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        Fixture second = pollingCandidate(2L, "1002", FixtureStatus.LIVE);
        stubPollingCandidates(first, second);
        when(fixtureStatusProvider.fetchStatuses(List.of("1001", "1002")))
                .thenReturn(Map.of("1001", FixtureStatus.LIVE, "1002", FixtureStatus.LIVE));
        when(matchStatProvider.fetchLiveStats(any(Fixture.class))).thenReturn(List.of());
        doThrow(new IllegalStateException("first fixture failed"))
                .when(eventProvider).pollFixture(1L);

        scheduler.pollLiveFixtures();

        verify(eventProvider).pollFixture(1L);
        verify(matchStatProvider).fetchLiveStats(second);
        verify(eventProvider).pollFixture(2L);
    }

    @Test
    @DisplayName("예정 경기의 API 상태가 LIVE면 내부 경기를 라이브로 전환한다")
    void marksScheduledFixtureLive() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        when(fixtureStatusProvider.fetchStatuses(List.of("1001")))
                .thenReturn(Map.of("1001", FixtureStatus.LIVE));
        when(matchStatProvider.fetchLiveStats(fixture)).thenReturn(List.of());

        scheduler.pollLiveFixtures();

        InOrder order = inOrder(
                fixtureStatusProvider, fixture, fixtureRepository, matchStatProvider, eventProvider);
        order.verify(fixtureStatusProvider).fetchStatuses(List.of("1001"));
        order.verify(fixture).markLive();
        order.verify(fixtureRepository).save(fixture);
        order.verify(matchStatProvider).fetchLiveStats(fixture);
        order.verify(eventProvider).pollFixture(1L);
    }

    @Test
    @DisplayName("FT를 감지하면 마지막 스탯을 저장하고 종료 뒤 55초 정리 대상으로 표시한다")
    void performsFinalDiffAndMarksFixtureClosingOnFullTime() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        when(fixtureStatusProvider.fetchStatuses(List.of("1001")))
                .thenReturn(Map.of("1001", FixtureStatus.FINISHED));
        when(matchStatProvider.fetchLiveStats(fixture)).thenReturn(List.of());

        scheduler.pollLiveFixtures();

        InOrder order = inOrder(
                matchStatProvider, eventProvider, eventIngestService, botContextFactory);
        order.verify(matchStatProvider).fetchLiveStats(fixture);
        order.verify(eventProvider).pollFixture(1L);
        order.verify(eventIngestService).onFullTime(1L);
        order.verify(botContextFactory).markFixtureClosing(1L, NOW);
    }

    @Test
    @DisplayName("취소·연기된 경기는 VOID로 전환하고 자동 배당 경로에 진입하지 않는다")
    void voidFixtureSkipsAutomaticPayoutPath() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.SCHEDULED);
        stubPollingCandidates(fixture);
        when(fixtureStatusProvider.fetchStatuses(List.of("1001")))
                .thenReturn(Map.of("1001", FixtureStatus.VOID));

        scheduler.pollLiveFixtures();

        verify(fixture).markVoid();
        verify(fixtureRepository).save(fixture);
        verify(botContextFactory).clearFixture(1L);
        verify(matchStatProvider, never()).fetchLiveStats(any(Fixture.class));
        verify(eventProvider, never()).pollFixture(1L);
        verify(eventIngestService, never()).onFullTime(1L);
    }

    @Test
    @DisplayName("FT 처리가 실패해도 마지막 평점은 55초 정리 대상으로 남긴다")
    void marksFixtureClosingEvenWhenFullTimeFails() {
        Fixture fixture = pollingCandidate(1L, "1001", FixtureStatus.LIVE);
        stubPollingCandidates(fixture);
        when(fixtureStatusProvider.fetchStatuses(List.of("1001")))
                .thenReturn(Map.of("1001", FixtureStatus.FINISHED));
        when(matchStatProvider.fetchLiveStats(fixture)).thenReturn(List.of());
        doThrow(new IllegalStateException("full time failed"))
                .when(eventIngestService).onFullTime(1L);

        scheduler.pollLiveFixtures();

        verify(botContextFactory).markFixtureClosing(1L, NOW);
    }

    private Fixture pollingCandidate(long fixtureId, String externalFixtureId, FixtureStatus status) {
        Fixture fixture = mock(Fixture.class);
        when(fixture.getId()).thenReturn(fixtureId);
        when(fixture.getExternalFixtureId()).thenReturn(externalFixtureId);
        when(fixture.getProvider()).thenReturn("API_FOOTBALL");
        when(fixture.getStatus()).thenReturn(status);
        when(fixture.getKickoffAt()).thenReturn(NOW.minusSeconds(60));
        return fixture;
    }

    private void stubPollingCandidates(Fixture... fixtureArray) {
        when(fixtureRepository.findByProviderAndStatusInAndKickoffAtBetween(
                "API_FOOTBALL",
                List.of(FixtureStatus.SCHEDULED, FixtureStatus.LIVE),
                NOW.minus(Duration.ofHours(4)),
                NOW.plus(Duration.ofHours(1))
        )).thenReturn(List.of(fixtureArray));
    }
}
