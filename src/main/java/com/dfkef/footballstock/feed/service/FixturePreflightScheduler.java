package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.event.FixtureScheduleChangedEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * <h2>API 경기의 킥오프 30분 전 사전 확인 작업을 예약한다.</h2>
 *
 * <p><strong>담당 범위</strong><br>
 * 이 클래스는 경기 일정을 직접 수집하지 않는다.<br>
 * {@link APIbasedSyncService#recheckFixture(long)}를 실행할 시각만 관리한다.</p>
 *
 * <p><strong>서버 재기동</strong><br>
 * 예약은 메모리에 있으므로 재기동하면 사라진다.<br>
 * 기동 완료 뒤 DB의 {@code SCHEDULED} 경기를 읽어 예약을 복구한다.</p>
 *
 * <p><strong>일정 변경</strong><br>
 * 킥오프나 상태가 바뀌면 커밋 후 이벤트를 받는다.<br>
 * 기존 예약을 취소하고 DB의 최신 경기 상태를 기준으로 다시 예약한다.</p>
 */
@Slf4j
@Component
public class FixturePreflightScheduler {

    private static final String PROVIDER = "API_FOOTBALL";
    private static final Duration PREFLIGHT_LEAD_TIME = Duration.ofMinutes(30);
    private static final Duration FAILED_PREFLIGHT_RETRY_DELAY = Duration.ofMinutes(5);

    private final TaskScheduler taskScheduler;
    private final FixtureRepository fixtureRepository;
    private final APIbasedSyncService apiBasedSyncService;
    private final Clock clock;
    private final Map<Long, ScheduledFuture<?>> preflightTaskMap = new ConcurrentHashMap<>();

    /**
     * 경기 사전 확인 작업을 실제 애플리케이션 스케줄러에 연결한다.
     *
     * @param taskScheduler Spring Boot가 제공하는 기본 작업 스케줄러
     * @param fixtureRepository 예약을 복구하고 경기 상태를 확인할 저장소
     * @param apiBasedSyncService 예약 시각에 선수 소속과 경기 일정을 재확인할 서비스
     * @param clock 예약 기준 시각을 한 번에 읽기 위한 시계
     */
    public FixturePreflightScheduler(
            @Qualifier("taskScheduler") TaskScheduler taskScheduler,
            FixtureRepository fixtureRepository,
            APIbasedSyncService apiBasedSyncService,
            Clock clock
    ) {
        this.taskScheduler = taskScheduler;
        this.fixtureRepository = fixtureRepository;
        this.apiBasedSyncService = apiBasedSyncService;
        this.clock = clock;
    }

    /**
     * <h4>애플리케이션 기동 뒤 DB의 예정 경기로 메모리 예약을 복구한다.</h4>
     *
     * <p>킥오프 30분 전이 지났지만 아직 시작 전이면 즉시 실행한다.<br>
     * 킥오프가 지난 경기는 5분 통합 폴링이 처리하므로 여기서 예약하지 않는다.</p>
     */
    @EventListener(ApplicationReadyEvent.class)
    public void restoreScheduledTasks() {
        fixtureRepository.findByProviderAndStatusOrderByKickoffAtAscIdAsc(
                        PROVIDER, FixtureStatus.SCHEDULED)
                .forEach(this::schedule);
    }

    /**
     * <h4>경기 변경이 커밋된 뒤 사전 확인 작업을 다시 예약한다.</h4>
     *
     * <p>이벤트에 든 시각으로 바로 예약하지 않고 DB에서 경기를 다시 읽는다.<br>
     * 커밋된 provider·상태·킥오프를 함께 확인하기 위해서다.<br>
     * API-Football의 {@code SCHEDULED} 경기만 새 작업을 만든다.</p>
     *
     * @param event 변경된 내부 경기 ID와 커밋 당시 킥오프를 담은 이벤트
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void reschedule(FixtureScheduleChangedEvent event) {
        cancel(event.fixtureId());
        fixtureRepository.findById(event.fixtureId())
                .filter(fixture -> PROVIDER.equals(fixture.getProvider()))
                .filter(fixture -> fixture.getStatus() == FixtureStatus.SCHEDULED)
                .ifPresent(this::schedule);
    }

    /**
     * <h4>현재 킥오프에서 30분을 뺀 시각에 사전 확인 작업을 예약한다.</h4>
     *
     * <p>같은 경기의 기존 작업은 먼저 취소한다.<br>
     * 실행 시각은 지났지만 아직 킥오프 전이면 놓친 확인을 즉시 실행한다.</p>
     *
     * @param fixture 재확인을 예약할 예정 경기
     */
    private void schedule(Fixture fixture) {
        cancel(fixture.getId());

        // 킥오프가 지난 경기는 5분 통합 폴링이 복구하므로 사전 확인을 중복 실행하지 않는다.
        Instant now = clock.instant();
        if (!fixture.getKickoffAt().isAfter(now)) {
            return;
        }

        // 30분 전 시각만 지났다면 기동 직후 실행해 놓친 소속 확인을 복구한다.
        Instant preflightAt = fixture.getKickoffAt().minus(PREFLIGHT_LEAD_TIME);
        Instant executionAt = preflightAt.isAfter(now) ? preflightAt : now.plusMillis(100);
        ScheduledFuture<?> scheduledTask = taskScheduler.schedule(
                () -> runPreflight(fixture.getId()), executionAt);
        if (scheduledTask != null) {
            preflightTaskMap.put(fixture.getId(), scheduledTask);
        }
        log.debug("Fixture preflight scheduled. fixtureId={}, executionAt={}",
                fixture.getId(), executionAt);
    }

    /**
     * <h4>예약 시각이 되면 선수 소속과 경기 일정을 재확인한다.</h4>
     *
     * <p><strong>재시도</strong><br>
     * 일부 선수의 소속 확인이 실패했고 킥오프까지 시간이 남았다면 5분 뒤 다시 예약한다.</p>
     *
     * <p><strong>실패 격리</strong><br>
     * 이 경기의 재확인 예외는 다른 경기 예약에 전파하지 않는다.</p>
     *
     * @param fixtureId 재확인할 내부 경기 ID
     */
    private void runPreflight(long fixtureId) {
        // 실행을 시작한 작업부터 Map에서 빼야 재확인 중 새로 예약된 작업을 지우지 않는다.
        preflightTaskMap.remove(fixtureId);
        try {
            boolean retryRequired = apiBasedSyncService.recheckFixture(fixtureId);
            if (retryRequired) {
                scheduleRetry(fixtureId);
            }
        } catch (RuntimeException exception) {
            log.error("Fixture preflight failed. fixtureId={}", fixtureId, exception);
        }
    }

    /**
     * 소속 확인에 실패한 경기의 프리플라이트를 현재 시각부터 5분 뒤 다시 예약한다.
     * 같은 경기의 기존 예약이 있으면 교체해 중복 실행을 막는다.
     *
     * @param fixtureId 다시 확인할 내부 경기 ID
     */
    private void scheduleRetry(long fixtureId) {
        cancel(fixtureId);
        Instant executionAt = clock.instant().plus(FAILED_PREFLIGHT_RETRY_DELAY);
        ScheduledFuture<?> scheduledTask = taskScheduler.schedule(
                () -> runPreflight(fixtureId), executionAt);
        if (scheduledTask != null) {
            preflightTaskMap.put(fixtureId, scheduledTask);
        }
        log.warn("Fixture preflight retry scheduled. fixtureId={}, executionAt={}",
                fixtureId, executionAt);
    }

    /**
     * <h4>경기의 기존 사전 확인 예약을 취소한다.</h4>
     *
     * <p>메모리 Map에서 예약을 제거한 뒤 아직 실행 전인 작업을 취소한다.<br>
     * {@code cancel(false)}를 사용하므로 실행 중인 작업은 강제로 끊지 않는다.</p>
     *
     * @param fixtureId 취소할 예약의 내부 경기 ID
     */
    private void cancel(long fixtureId) {
        ScheduledFuture<?> scheduledTask = preflightTaskMap.remove(fixtureId);
        if (scheduledTask != null) {
            scheduledTask.cancel(false);
        }
    }
}
