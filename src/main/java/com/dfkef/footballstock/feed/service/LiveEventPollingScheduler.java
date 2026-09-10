package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.event.FixtureScheduleChangedEvent;
import com.dfkef.footballstock.feed.provider.ApiFootballEventProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import com.dfkef.footballstock.feed.provider.ApiFootballRequestLimitException;
import com.dfkef.footballstock.feed.provider.ApiFootballMatchStatProvider;
import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.FixtureSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * <h2>API-Football 경기의 상태·스탯·이벤트를 주기적으로 수집한다.</h2>
 *
 * <p><strong>한 회차의 실행 순서</strong></p>
 * <ol>
 *     <li>이미 {@code LIVE}인 경기와 폴링 시작 시각에 도달한 {@code SCHEDULED} 경기를 조회한다.</li>
 *     <li>외부 경기 번호를 묶어 {@code /fixtures?ids=...}로 조회한다.</li>
 *     <li>같은 응답에서 일정과 상태를 갱신하고, LIVE 스탯·이벤트 또는 FT 최종 데이터를 저장한다.</li>
 *     <li>FT 뒤에는 보유량 스냅샷을 확정하고, 별도 정산 스케줄러가 유예 만료 후 배당을 지급한다.</li>
 * </ol>
 *
 * <p><strong>배당률이 없는 경기</strong><br>
 * LIVE 응답이면 상태·스탯·이벤트 반영을 보류한다.<br>
 * FINISHED 응답이면 API-Football 배당률 조회를 다시 실행해 종료 여부를 결정한다.</p>
 *
 * <p><strong>트랜잭션 범위</strong><br>
 * 경기마다 독립된 트랜잭션을 사용한다.<br>
 * 한 경기의 실패는 같은 회차의 다른 경기를 막지 않는다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LiveEventPollingScheduler {

    private static final long POLLING_INTERVAL_MILLIS = 300_000L;
    private static final Duration POLLING_LEAD_TIME = Duration.ofMinutes(4);

    private final FixtureRepository fixtureRepository;
    private final ApiFootballFixtureProvider fixtureProvider;
    private final ApiFootballMatchStatProvider matchStatProvider;
    private final ApiFootballEventProvider eventProvider;
    private final EventIngestService eventIngestService;
    private final StatIngestService statIngestService;
    private final BotContextFactory botContextFactory;
    private final APIbasedSyncService apiBasedSyncService;
    private final FeedAdminAlertService adminAlertService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /**
     * <h4>폴링 대상 경기를 조회하고 상태에 맞는 수집 경로를 실행한다.</h4>
     *
     * <p><strong>실행 주기</strong><br>
     * {@code fixedDelay = 300_000}은 이전 실행이 끝난 뒤 5분 후 다음 회차를 시작한다.</p>
     *
     * <p><strong>조회 범위</strong><br>
     * {@code POLLING_LEAD_TIME = 4분}은 예약 시각이 아니라 예정 경기를 고르는 상한이다.<br>
     * 서버 중단 중 킥오프가 지난 경기도 복구하기 위해 과거 하한은 두지 않는다.</p>
     *
     * <p><strong>외부 API 호출</strong><br>
     * 상태·이벤트·선수 스탯은 같은 {@code /fixtures} 응답에서 받는다.<br>
     * 상태 확인 뒤 같은 경기를 다시 호출하지 않는다.</p>
     *
     * <p><strong>실패 처리</strong></p>
     * <ul>
     *     <li>LIVE 스탯 실패는 이벤트 수집을 막지 않는다.</li>
     *     <li>FT 최종 스탯 누락은 해당 경기만 롤백한다.</li>
     *     <li>경기 하나의 실패는 다른 경기에 전파하지 않는다.</li>
     * </ul>
     */
    @Scheduled(fixedDelay = POLLING_INTERVAL_MILLIS)
    public void pollLiveFixtures() {
        if (apiBasedSyncService.isRequestLimitPaused()) {
            return;
        }
        Instant now = clock.instant();

        // LIVE 전체와 시작 4분 전까지 도달한 SCHEDULED를 읽어 재기동 중 누락도 복구한다.
        List<Fixture> fixtureList = fixtureRepository.findPollingCandidates(
                "API_FOOTBALL", FixtureStatus.SCHEDULED, FixtureStatus.LIVE,
                now.plus(POLLING_LEAD_TIME));
        if (fixtureList.isEmpty()) {
            return;
        }

        // 상태·이벤트·선수 스탯을 같은 /fixtures 응답에서 한 번에 받는다.
        Map<String, FixtureSnapshot> snapshotMap;
        try {
            snapshotMap = fixtureProvider.fetchByIds(
                    fixtureList.stream().map(Fixture::getExternalFixtureId).toList());
        } catch (ApiFootballRequestLimitException exception) {
            apiBasedSyncService.pauseForRequestLimit(exception);
            return;
        }

        // 경기 하나의 실패가 나머지 경기 수집을 중단시키지 않도록 개별 처리한다.
        fixtureList.forEach(fixture -> {
            try {

                FixtureSnapshot snapshot = snapshotMap.get(fixture.getExternalFixtureId());
                if (snapshot == null) {
                    log.warn("API-Football fixture snapshot missing. fixtureId={}", fixture.getId());
                    return;
                }

                PollOutcome outcome = transactionTemplate.execute(status ->
                        pollFixture(fixture.getId(), snapshot, now));

                if (outcome == PollOutcome.VOID) {
                    botContextFactory.clearFixture(fixture.getId());
                } else if (outcome == PollOutcome.FINISHED) {
                    botContextFactory.markFixtureClosing(fixture.getId(), now);
                }

            } catch (RuntimeException exception) {
                log.warn("Live fixture poll failed. fixtureId={}", fixture.getId(), exception);
            }
        });
    }

    /**
     * <h4>통합 API 스냅샷 한 건을 잠근 경기 하나에 반영한다.</h4>
     *
     * <p><strong>처리 순서</strong></p>
     * <ul>
     *     <li>일정 정보 갱신 뒤 VOID·FINISHED·LIVE·시작 전 순서로 분기</li>
     *     <li>종료 경기의 마지막 스탯·이벤트·FT 보유량은 같은 트랜잭션으로 저장</li>
     * </ul>
     *
     * @param fixtureId 처리할 내부 경기 ID
     * @param snapshot 상태·스탯·이벤트가 함께 든 API 스냅샷
     * @param receivedAt 이번 폴링에서 한 번 고정한 수신 시각
     * @return 커밋 뒤 봇 평점 메모리를 정리할 방법
     */
    private PollOutcome pollFixture(
            long fixtureId,
            FixtureSnapshot snapshot,
            Instant receivedAt
    ) {
        Fixture fixture = fixtureRepository.findWithLockById(fixtureId)
                .orElseThrow(() -> new IllegalStateException(
                        "Fixture not found. fixtureId=" + fixtureId));

        // API 조회 중 상태가 바뀌었다면 오래된 응답으로 종료·정산 결과를 다시 처리하지 않는다.
        if (fixture.getStatus() != FixtureStatus.SCHEDULED
                && fixture.getStatus() != FixtureStatus.LIVE) {
            return PollOutcome.NONE;
        }

        FixtureStatus previousStatus = fixture.getStatus();

        // API가 알려준 팀·대회·연기 시각을 먼저 반영한다.
        boolean kickoffChanged =
                fixture.updateFromApi(
                        snapshot.externalCompetitionId(), snapshot.competition(),
                        snapshot.homeExternalTeamId(), snapshot.homeTeam(),
                        snapshot.awayExternalTeamId(), snapshot.awayTeam(),
                        snapshot.kickoffAt()
                );

        // VOID는 배당 경로를 타지 않고 평점 스냅샷만 지운다.
        if (snapshot.status() == FixtureStatus.VOID) {

            fixture.markVoid();
            fixtureRepository.save(fixture);
            publishScheduleChange(fixture, kickoffChanged, previousStatus);

            return PollOutcome.VOID;
        }

        /*
            경기 종료 상태
                : 종료 직전 스탯과 이벤트까지 받은 뒤 FT 보유 스냅샷을 확정한다.
        */
        if (snapshot.status() == FixtureStatus.FINISHED) {

            // 경기 끝났는데 아직도 odds 안들어오면 버려
            if (fixture.getOddsSnapshottedAt() == null) {
                APIbasedSyncService.OddsFetchResult oddsFetchResult =
                        apiBasedSyncService.fetchAndSnapshotOdds(fixture.getId());
                if (oddsFetchResult == APIbasedSyncService.OddsFetchResult.ALL_EMPTY) {
                    fixture.markVoid();
                    fixtureRepository.save(fixture);
                    adminAlertService.alert(
                            "Full-time fixture has no odds and was marked VOID. fixtureId={}",
                            fixture.getId());
                    publishScheduleChange(fixture, kickoffChanged, previousStatus);
                    return PollOutcome.VOID;
                }
                if (oddsFetchResult == APIbasedSyncService.OddsFetchResult.ERROR) {
                    return PollOutcome.NONE;
                }
            }

            // FT 응답의 마지막 스탯은 평점 스냅샷과 배당 입력에 같은 값으로 남긴다.
            List<StatLine> finalStatLineList = pollStats(
                    fixture, snapshot, receivedAt, true);
            statIngestService.ingest(fixture.getId(), finalStatLineList);
            eventProvider.ingestSnapshot(fixture.getId(), snapshot.eventListNode());

            // 여기서는 FT 보유량만 확정한다. 실제 지급은 유예(하루) 뒤 정산 직전 마지막 확인을 거쳐 실행된다.
            eventIngestService.onFullTime(fixture.getId());
            publishScheduleChange(fixture, kickoffChanged, previousStatus);
            return PollOutcome.FINISHED;
        }

        if (snapshot.status() == FixtureStatus.LIVE) {
            if (fixture.getOddsSnapshottedAt() == null) {
                // w가 없으면 상태·스탯·이벤트는 올리지 않고 다음 5분 폴링 회차를 기다린다.
                fixtureRepository.save(fixture);
                publishScheduleChange(fixture, kickoffChanged, previousStatus);
                return PollOutcome.NONE;
            }

            // API가 진행 중이라고 알린 경기를 내부 LIVE로 바꿔 다음 폴링 후보로 유지한다.
            fixture.markLive();
            fixtureRepository.save(fixture);

            // 팀·평점을 이벤트보다 먼저 공급해 첫 이벤트도 올바른 팀으로 판단한다.
            pollStats(fixture, snapshot, receivedAt, false);
            eventProvider.ingestSnapshot(fixture.getId(), snapshot.eventListNode());
            publishScheduleChange(fixture, kickoffChanged, previousStatus);
            return PollOutcome.NONE;
        }

        // 아직 시작 전이면 연기 등으로 바뀐 킥오프 정보만 저장한다.
        fixtureRepository.save(fixture);
        publishScheduleChange(fixture, kickoffChanged, previousStatus);
        return PollOutcome.NONE;
    }

    /*
        PRIVATE
     */

    /**
     * <h4>같은 경기 응답의 선수 스탯을 봇이 읽는 최신 평점으로 변환한다.</h4>
     *
     * <p><strong>실패 처리</strong></p>
     * <ul>
     *     <li>LIVE: 이벤트 수집을 계속할 수 있도록 빈 목록 반환</li>
     *     <li>FT: 최종 평점 없는 정산을 막기 위해 예외를 다시 전달</li>
     * </ul>
     *
     * @param fixture 스탯이 속한 내부 경기
     * @param snapshot 상태·이벤트·선수 스탯이 함께 든 API 응답 한 건
     * @param receivedAt 이번 폴링 회차에서 고정한 수신 시각
     * @param required {@code true}면 빈 스탯이나 변환 실패를 허용하지 않음
     * @return 저장과 최종 정산 입력으로 재사용할 표준 선수 스탯 목록
     */
    private List<StatLine> pollStats(
            Fixture fixture,
            FixtureSnapshot snapshot,
            Instant receivedAt,
            boolean required
    ) {
        try {
            // 같은 API 응답의 전 선수 행은 하나의 자연키 스냅샷으로 묶는다.
            List<StatLine> statLineList = matchStatProvider.normalize(
                    fixture, snapshot.playerStatListNode());
            if (required && statLineList.isEmpty()) {
                throw new IllegalStateException(
                        "Final player stats are missing. fixtureId=" + fixture.getId());
            }
            String ratingSnapshotId = "API_FOOTBALL|" + fixture.getExternalFixtureId()
                    + "|" + receivedAt.toEpochMilli();
            statLineList.forEach(statLine -> botContextFactory.updateRating(
                    fixture.getId(),
                    statLine.externalPlayerId(),
                    statLine.externalTeamId(),
                    statLine.ratingMilli(),
                    ratingSnapshotId,
                    receivedAt
            ));
            return statLineList;
        } catch (RuntimeException exception) {
            if (required) {
                throw exception;
            }
            log.warn("Live match stat poll failed. fixtureId={}", fixture.getId(), exception);
            return List.of();
        }
    }

    /**
     * <h4>킥오프 또는 내부 상태가 바뀐 경우에만 예약 갱신 이벤트를 발행한다.</h4>
     *
     * <p>이벤트는 커밋 뒤 처리된다.<br>
     * 롤백된 경기 변경으로 사전 확인 예약이 움직이지 않는다.</p>
     *
     * @param fixture 변경 반영이 끝난 경기
     * @param kickoffChanged API 반영으로 킥오프가 바뀌었는지 여부
     * @param previousStatus API 반영 전 내부 경기 상태
     */
    private void publishScheduleChange(
            Fixture fixture,
            boolean kickoffChanged,
            FixtureStatus previousStatus
    ) {
        if (kickoffChanged || previousStatus != fixture.getStatus()) {
            eventPublisher.publishEvent(new FixtureScheduleChangedEvent(
                    fixture.getId(), fixture.getKickoffAt()));
        }
    }

    /**
     * <h4>경기 트랜잭션 커밋 뒤 수행할 봇 평점 메모리 후처리</h4>
     *
     * <ul>
     *     <li>{@code NONE}: 평점 메모리를 유지한다.</li>
     *     <li>{@code VOID}: 배당·봇 반응 대상이 아니므로 즉시 제거한다.</li>
     *     <li>{@code FINISHED}: 마지막 평점 반응 시간을 보장한 뒤 제거하도록 예약한다.</li>
     * </ul>
     */
    private enum PollOutcome {
        NONE,
        VOID,
        FINISHED
    }
}
