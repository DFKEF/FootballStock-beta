package com.dfkef.footballstock.feed.service;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link FixtureSettlementScheduler#tick} — 마지막 확인 결과에 따른 정산·재시도 스펙 (System Structure §5.7).
 */
class FixtureSettlementSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-09-07T12:00:00Z");
    private static final long FAILED_FIXTURE_ID = 1L;
    private static final long CHECKED_FIXTURE_ID = 2L;

    private FixtureSettlementService fixtureSettlementService;
    private Clock clock;
    private FixtureSettlementScheduler scheduler;

    @BeforeEach
    void setUp() {
        fixtureSettlementService = mock(FixtureSettlementService.class);
        clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW);
        scheduler = new FixtureSettlementScheduler(fixtureSettlementService, clock);
    }

    @Test
    @DisplayName("마지막 확인이 돌려주지 않은 경기는 정산하지 않는다")
    void uncheckedFixtureIsNotSettled() {
        when(fixtureSettlementService.findDueFixtureIds()).thenReturn(List.of(FAILED_FIXTURE_ID));
        when(fixtureSettlementService.finalCheck(List.of(FAILED_FIXTURE_ID))).thenReturn(Set.of());

        scheduler.tick();

        verify(fixtureSettlementService, never()).settleFixture(FAILED_FIXTURE_ID);
    }

    @Test
    @DisplayName("실패한 경기는 5분 안의 틱에서는 마지막 확인에 넘기지 않고, 5분 뒤 틱에서는 넘긴다")
    void failedFixtureRetriesAfterFiveMinutes() {
        when(fixtureSettlementService.findDueFixtureIds()).thenReturn(List.of(FAILED_FIXTURE_ID));
        when(fixtureSettlementService.finalCheck(List.of(FAILED_FIXTURE_ID))).thenReturn(Set.of());
        when(clock.instant()).thenReturn(
                NOW,
                NOW.plus(Duration.ofMinutes(1)),
                NOW.plus(Duration.ofMinutes(5)));

        scheduler.tick();   // 실패 → 5분 뒤로 기억
        scheduler.tick();   // 1분 뒤 → 넘기지 않는다
        scheduler.tick();   // 5분 뒤 → 다시 넘긴다

        verify(fixtureSettlementService, times(2)).finalCheck(List.of(FAILED_FIXTURE_ID));
    }

    @Test
    @DisplayName("정산이 예외로 실패한 경기는 5분 안의 다음 틱에서 마지막 확인에 넘기지 않는다")
    void settlementFailureAlsoWaitsFiveMinutes() {
        when(fixtureSettlementService.findDueFixtureIds()).thenReturn(List.of(CHECKED_FIXTURE_ID));
        when(fixtureSettlementService.finalCheck(List.of(CHECKED_FIXTURE_ID)))
                .thenReturn(Set.of(CHECKED_FIXTURE_ID));
        doThrow(new IllegalStateException("settlement failed"))
                .when(fixtureSettlementService).settleFixture(CHECKED_FIXTURE_ID);
        when(clock.instant()).thenReturn(NOW, NOW.plus(Duration.ofMinutes(1)));

        scheduler.tick();   // 마지막 확인 통과 → 정산 실패 → 5분 뒤로 기억
        scheduler.tick();   // 1분 뒤 → 넘기지 않는다

        verify(fixtureSettlementService, times(1)).finalCheck(List.of(CHECKED_FIXTURE_ID));
    }

    @Test
    @DisplayName("마지막 확인이 돌려준 경기는 정산한다")
    void checkedFixtureIsSettled() {
        when(fixtureSettlementService.findDueFixtureIds())
                .thenReturn(List.of(FAILED_FIXTURE_ID, CHECKED_FIXTURE_ID));
        when(fixtureSettlementService.finalCheck(List.of(FAILED_FIXTURE_ID, CHECKED_FIXTURE_ID)))
                .thenReturn(Set.of(CHECKED_FIXTURE_ID));

        scheduler.tick();

        verify(fixtureSettlementService).settleFixture(CHECKED_FIXTURE_ID);
        verify(fixtureSettlementService, never()).settleFixture(FAILED_FIXTURE_ID);
    }
}
