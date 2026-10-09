package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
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
import com.dfkef.footballstock.global.common.MarketConfigService;
import jakarta.annotation.PostConstruct;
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
 * FINISHED 응답이면 API-Football 배당률 조회를 한 번 더 실행한다. 끝내 없어도 종료 처리하고, 정산 직전 확인에서 보류한다.</p>
 *
 * <p><strong>트랜잭션 범위</strong><br>
 * 경기마다 독립된 트랜잭션을 사용한다.<br>
 * 한 경기의 실패는 같은 회차의 다른 경기를 막지 않는다.</p>
 *
 * <p><strong>커밋 뒤 후처리</strong><br>
 * 트랜잭션이 끝난 경기만 {@code BotInputLifecycle}에 평점을 공급한다.<br>
 * {@code VOID}면 봇 평점 메모리를 바로 지우고, {@code FINISHED}면 5분 뒤 정리하도록 표시한다.</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LiveEventPollingScheduler {

    private static final String POLLING_INTERVAL_MILLIS = "live_polling_interval_millis";  // market_config 키: 폴링 주기(ms)
    private static final Duration MIN_POLLING_LEAD_TIME = Duration.ofMinutes(1);  // 예정 경기 조회 여유의 최솟값

    private final FixtureRepository fixtureRepository;
    private final ApiFootballFixtureProvider fixtureProvider;
    private final ApiFootballMatchStatProvider matchStatProvider;
    private final ApiFootballEventProvider eventProvider;
    private final EventIngestService eventIngestService;
    private final StatIngestService statIngestService;
    private final BotInputLifecycle botInputLifecycle;
    private final APIbasedSyncService apiBasedSyncService;
    private final FeedAdminAlertService adminAlertService;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final MarketConfigService marketConfigService;

    /** {@link #initialize}가 기동 때 정하는 예정 경기 조회 여유 — 폴링 주기와 같고 최소 1분. */
    private Duration pollingLeadTime;

    /**
     * <h4>서버 기동 때 관리자가 정한 폴링 주기로 킥오프 전 대기 구간을 계산한다.</h4>
     *
     * <p><strong>대기 구간</strong></p>
     * <ul>
     *     <li>폴링 주기와 같다. 5분이면 킥오프까지 5분 미만 남은 경기부터 폴링한다.</li>
     *     <li>주기가 1분 미만이면 1분으로 고정한다. 30초면 킥오프까지 1분 미만 남은 경기부터 폴링한다.</li>
     * </ul>
     *
     * <p>폴링 주기와 같은 기동 시점에 읽으므로 설정을 바꾸면 재시작 뒤 둘이 함께 반영된다.</p>
     */
    @PostConstruct
    public void initialize() {
        Duration pollingInterval = Duration.ofMillis(
                marketConfigService.getLong(POLLING_INTERVAL_MILLIS));
        pollingLeadTime = pollingInterval.compareTo(MIN_POLLING_LEAD_TIME) < 0
                ? MIN_POLLING_LEAD_TIME
                : pollingInterval;
    }

    /**
     * <h4>폴링 대상 경기를 조회하고 상태에 맞는 수집 경로를 실행한다.</h4>
     *
     * <p><strong>실행 주기</strong><br>
     * 이전 실행이 끝난 뒤 관리자가 정한 {@code live_polling_interval_millis}만큼 기다렸다가 다음 회차를 시작한다.<br>
     * 이 값은 서버 기동 때 한 번 읽으므로 바꾸면 재시작해야 반영된다.</p>
     *
     * <p><strong>조회 범위</strong><br>
     * {@code pollingLeadTime = 폴링 주기(최소 1분)}은 예약 시각이 아니라 예정 경기를 고르는 상한이다.<br>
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
    @Scheduled(fixedDelayString = "#{@marketConfigService.getLong('" + POLLING_INTERVAL_MILLIS + "')}")
    public void pollLiveFixtures() {
        if (apiBasedSyncService.isRequestLimitPaused()) {
            return;
        }
        Instant now = clock.instant();

        // LIVE 전체와 시작 폴링 주기(최소 1분) 전까지 도달한 SCHEDULED를 읽어 재기동 중 누락도 복구한다.
        List<Fixture> fixtureList = fixtureRepository.findPollingCandidates(
                "API_FOOTBALL", FixtureStatus.SCHEDULED, FixtureStatus.LIVE,
                now.plus(pollingLeadTime));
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

                PollResult result = transactionTemplate.execute(status ->
                        pollFixture(fixture.getId(), snapshot, now));

                /*
                    트랜잭션이 정상 완료된 평점만 봇 메모리에 공개한다.
                    스냅샷 키 = provider|외부 경기 번호|이번 회차 수신 시각(ms). 회차마다 새 키라 폴링 평점이 회차별로 따로 쌓인다.
                 */
                String ratingSnapshotId = "API_FOOTBALL|" + fixture.getExternalFixtureId()
                        + "|" + now.toEpochMilli();
                result.statLineList().stream()
                        .forEach(statLine -> {
                            // 출전 0분인데 평점이 0으로 온 행은 평점 없음(null)으로 넘긴다.
                            Integer ratingMilliForBot = statLine.minutes() == 0
                                    && Integer.valueOf(0).equals(statLine.ratingMilli())
                                    ? null
                                    : statLine.ratingMilli();
                            botInputLifecycle.updateRating(
                                    fixture.getId(),
                                    statLine.externalPlayerId(),
                                    statLine.externalTeamId(),
                                    ratingMilliForBot,
                                    ratingSnapshotId,
                                    now
                            );
                        });

                if (result.outcome() == PollOutcome.VOID) {
                    botInputLifecycle.clearFixture(fixture.getId());
                } else if (result.outcome() == PollOutcome.FINISHED) {
                    botInputLifecycle.markFixtureClosing(fixture.getId(), now);
                }

            } catch (RuntimeException exception) {
                log.warn("Live fixture poll failed. fixtureId={}", fixture.getId(), exception);
            }
        });
    }


    /*
        PRIVATE
     */

    /**
     * <h4>통합 API 스냅샷 한 건을 잠근 경기 하나에 반영한다.</h4>
     *
     * <p><strong>처리 순서</strong></p>
     * <ul>
     *     <li>일정 정보 갱신 뒤 VOID·FINISHED·LIVE·시작 전 순서로 분기</li>
     *     <li>종료 경기의 마지막 스탯·이벤트·FT 보유량은 같은 트랜잭션으로 저장</li>
     * </ul>
     * <p>
     * <b>호출하는 곳</b> — {@link #pollLiveFixtures}(경기마다 {@code transactionTemplate} 트랜잭션 하나).
     *
     * @param fixtureId 처리할 내부 경기 ID
     * @param snapshot 상태·스탯·이벤트가 함께 든 API 스냅샷
     * @param receivedAt 이번 폴링에서 한 번 고정한 수신 시각
     * @return 커밋 뒤 공개할 평점과 봇 메모리를 정리할 방법
     */
    private PollResult pollFixture(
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
            return new PollResult(PollOutcome.NONE, List.of());
        }

        // API 반영 전 상태. 바뀌었으면 커밋 뒤 사전 확인 예약을 다시 계산하도록 이벤트를 발행한다.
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

            return new PollResult(PollOutcome.VOID, List.of());
        }

        /*
            경기 종료 상태
                : 종료 직전 스탯과 이벤트까지 받은 뒤 FT 보유 스냅샷을 확정한다.
        */
        if (snapshot.status() == FixtureStatus.FINISHED) {

            // 경기 끝났는데 아직도 odds 안들어오면 한 번 더 받아 보고, 끝내 없으면 종료 처리한 뒤 정산 직전에 보류된다
            if (fixture.getOddsSnapshottedAt() == null) {
                APIbasedSyncService.OddsFetchResult oddsFetchResult =
                        apiBasedSyncService.fetchAndSnapshotOdds(fixture.getId());
                if (oddsFetchResult == APIbasedSyncService.OddsFetchResult.ALL_EMPTY) {
                    adminAlertService.alert(
                            "Full-time fixture has no odds; settlement will be held. fixtureId={}",
                            fixture.getId());
                }
                // 조회 자체가 실패했으면 FT 처리를 미루고 다음 회차에 다시 받아 본다.
                if (oddsFetchResult == APIbasedSyncService.OddsFetchResult.ERROR) {
                    return new PollResult(PollOutcome.NONE, List.of());
                }
            }

            // FT 응답의 마지막 스탯은 평점 스냅샷과 배당 입력에 같은 값으로 남긴다.
            List<StatLine> finalStatLineList = pollStats(fixture, snapshot, true);
            statIngestService.ingest(fixture.getId(), finalStatLineList);
            eventProvider.ingestSnapshot(fixture.getId(), snapshot.eventListNode());

            // 여기서는 FT 보유량만 확정한다. 실제 지급은 유예(하루) 뒤 정산 직전 마지막 확인을 거쳐 실행된다.
            eventIngestService.onFullTime(fixture.getId());
            publishScheduleChange(fixture, kickoffChanged, previousStatus);
            return new PollResult(PollOutcome.FINISHED, finalStatLineList);
        }

        if (snapshot.status() == FixtureStatus.LIVE) {
            if (fixture.getOddsSnapshottedAt() == null) {
                // w가 없으면 상태·스탯·이벤트는 올리지 않고 다음 폴링 회차를 기다린다.
                fixtureRepository.save(fixture);
                publishScheduleChange(fixture, kickoffChanged, previousStatus);
                return new PollResult(PollOutcome.NONE, List.of());
            }

            // API가 진행 중이라고 알린 경기를 내부 LIVE로 바꿔 다음 폴링 후보로 유지한다.
            fixture.markLive();
            fixtureRepository.save(fixture);

            // 팀·평점을 이벤트보다 먼저 공급해 첫 이벤트도 올바른 팀으로 판단한다.
            List<StatLine> statLineList = pollStats(fixture, snapshot, false);
            eventProvider.ingestSnapshot(fixture.getId(), snapshot.eventListNode());
            publishScheduleChange(fixture, kickoffChanged, previousStatus);
            return new PollResult(PollOutcome.NONE, statLineList);
        }

        // 아직 시작 전이면 연기 등으로 바뀐 킥오프 정보만 저장한다.
        fixtureRepository.save(fixture);
        publishScheduleChange(fixture, kickoffChanged, previousStatus);
        return new PollResult(PollOutcome.NONE, List.of());
    }

    /**
     * <h4>같은 경기 응답의 선수 스탯을 봇이 읽는 최신 평점으로 변환한다.</h4>
     *
     * <p><strong>실패 처리</strong></p>
     * <ul>
     *     <li>LIVE: 이벤트 수집을 계속할 수 있도록 빈 목록 반환</li>
     *     <li>FT: 최종 평점 없는 정산을 막기 위해 예외를 다시 전달</li>
     * </ul>
     * <p>
     * <b>호출하는 곳</b> — {@link #pollFixture}(LIVE는 {@code required = false}, FT는 {@code true}).
     *
     * @param fixture 스탯이 속한 내부 경기
     * @param snapshot 상태·이벤트·선수 스탯이 함께 든 API 응답 한 건
     * @param required {@code true}면 빈 스탯이나 변환 실패를 허용하지 않음
     * @return 저장과 최종 정산 입력으로 재사용할 표준 선수 스탯 목록
     */
    private List<StatLine> pollStats(
            Fixture fixture,
            FixtureSnapshot snapshot,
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
     * <p>
     * <b>호출하는 곳</b> — {@link #pollFixture}의 상태 분기마다.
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

    /**
     * {@code pollFixture} 트랜잭션 결과. 커밋 뒤 {@code pollLiveFixtures}가 봇 메모리 후처리에 쓴다.
     *
     * @param outcome 봇 평점 메모리를 어떻게 정리할지
     * @param statLineList 봇에게 공개할 이번 응답의 선수 스탯. 반영하지 않은 회차면 빈 목록
     */
    private record PollResult(PollOutcome outcome, List<StatLine> statLineList) {
    }
}
