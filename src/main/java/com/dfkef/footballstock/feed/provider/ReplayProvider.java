package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.dto.AdminReplayResponse;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.feed.provider.dto.ReplayRatingSnapshot;
import com.dfkef.footballstock.feed.provider.dto.StatLine;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.StatIngestService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * MVP 핵심 개발 도구 (§8.1).
 * <p>
 * 지난 시즌 실경기 이벤트 시퀀스를 JSON 픽스처로 저장해두고 90분을 3분으로
 * (배속 조절 가능) 압축 재생한다.<br>뉴스 이벤트(D17)도 픽스처에 포함할 수 있다.
 * 봇·체결·배당 반복 테스트와 데모의 심장.
 * <p>
 * 픽스처 파일은 관리자가 업로드해 DB에 보관한 것을 {@code ReplayBasedSyncService}·{@code ReplayFixtureOddsProvider}와
 * 같은 {@link ReplayFixtureFileReader}로 읽고, 보관 이름은 {@code {externalFixtureId}.json}이다 —
 * 재생은 내부 fixture ID로 시작되므로 이름 규칙이 있어야 파일을 찾을 수 있다.
 * {@code events} 블록은 {@link NormalizedEvent}에서 {@code provider}·{@code fixtureId}를 뺀 필드와
 * 1:1이라 정규화 없이 그대로 읽는다.
 * API 원본을 우리 모양으로 옮기는 일은 픽스처를 만들 때 한 번 끝낸다 (재생은 결정론이어야 한다, D31).
 * <p>
 * 한 파일에서 이 클래스가 재생에 쓰는 블록은 셋이다.
 * <ul>
 *   <li>{@code events} — 적힌 경기 분이 되면 {@link EventIngestService#ingest}로 저장한다
 *   <li>{@code ratingSnapshots} — 적힌 경기 분이 되면 {@link BotInputLifecycle#updateRating}으로
 *       봇에게 평점을 공급한다
 *   <li>{@code stats} — 이벤트·평점이 모두 끝나면 {@link StatIngestService#ingest}로 최종 스탯을 저장한다
 * </ul>
 * 경기 정보와 {@code odds}는 재생 전에 {@code ReplayBasedSyncService.prepareFromFixtureFile}이 읽어
 * {@code SCHEDULED} 경기로 등록해 둔다. {@link #start}는 그렇게 준비된 경기 ID를 받는다.
 *
 * <pre>
 * {
 *   "externalFixtureId": "1208037",
 *   "odds": { ... },
 *   "ratingSnapshots": [
 *     {"ratingSnapshotId": "1208037-rs1", "minute": 1, "stats": [ ... ]}
 *   ],
 *   "events": [
 *     {"externalEventId": "1208037|12|GOAL", "minute": 12, "eventType": "GOAL",
 *      "externalPlayerId": 1100, "externalTeamId": 50, "playerName": "E. Haaland",
 *      "supersedesExternalEventId": null}
 *   ],
 *   "stats": [ ... ]
 * }
 * </pre>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReplayProvider implements MatchEventProvider {

    private final FixtureRepository fixtureRepository;              // 재생할 경기 조회와 LIVE 저장
    private final EventIngestService eventIngestService;            // 이벤트 저장과 FT 처리
    private final StatIngestService statIngestService;              // 두 큐가 끝난 뒤 최종 스탯 저장
    private final ReplayMatchStatProvider replayMatchStatProvider;  // stats·ratingSnapshots 블록 읽기
    private final BotInputLifecycle botInputLifecycle;              // 봇에게 평점 공급, FT 뒤 평점 메모리 정리 예약
    private final ReplayFixtureFileReader fixtureFileReader;        // events 블록이 든 보관 픽스처 JSON 읽기
    private final Clock clock;                                      // 재생 시작·경과·수신 시각의 기준 (테스트는 고정 시계)

    private final SimpMessagingTemplate messagingTemplate;          // 경기 분을 STOMP 주소로 전송
    // 경기 분 전송 주소 /topic/admin/fixture/{fixtureId}/replay의 앞·뒤 조각이다.
    private static final String DESTINATION_PREFIX = "/topic/admin/fixture/";
    private static final String DESTINATION_SUFFIX = "/replay";

    /**
     * 재생 틱 간격(ms). 이전 틱이 끝난 뒤 이만큼 쉬고 다음 틱을 돈다({@code fixedDelay}).
     * 30배속이면 경기 1분이 2초라 이 간격으로 충분하다.
     */
    private static final long TICK_MILLIS = 1_000L;

    /**
     * 재생 중인 경기 ID별 재생 상태 — {@link #start}가 넣고, {@link #tick}이 순회하다 끝난 경기를 빼고,
     * {@link #stop}이 꺼낸다. 관리자 요청 스레드와 스케줄러 스레드가 함께 만지므로 동시성 맵을 쓴다.
     */
    private final Map<Long, ReplaySession> runningReplayMap = new ConcurrentHashMap<>();

    /** 재생한 이벤트의 provider 값. 이벤트 중복 검사 키 {@code (provider, externalEventId)}의 앞부분이 된다. */
    @Override
    public String providerKey() {
        return "REPLAY";
    }

    /**
     * 리플레이를 시작한다.
     * <p>
     * 여기서는 픽스처 파일에서 재생할 이벤트·평점을 큐에 담고 경기를 LIVE로 연 뒤 등록만 하고,
     * 실제 발사는 {@link #tick}이 한다 — {@code 12분} 이벤트는 30배속에서 시작 24초가 지난 뒤
     * 첫 틱에 ingest된다. 발사 순서는 픽스처 순서 그대로라 같은 픽스처는 같은 재생이 된다 (D31).
     * <p>
     * 파일 읽기와 검증이 모두 끝난 뒤에 경기 상태를 바꾸므로, 그 전에 실패하면 경기는 그대로 남는다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminReplayController.start}({@code POST /api/admin/replay/{fixtureId}/start}, 기본 30배속).
     *
     * @param fixtureId      재생할 경기 ID ({@code ReplayBasedSyncService}로 준비한 경기)
     * @param speedMultiplier 배속 (예: {@code 30}이면 30배속)
     * @throws IllegalArgumentException 배속이 0 이하이거나, 이벤트 종류·teamSide 값이 잘못됐을 때
     * @throws IllegalStateException    이미 재생 중이거나, 경기·보관된 픽스처 파일이 없거나, 이벤트 필수 필드가 비었을 때
     */
    public void start(long fixtureId, int speedMultiplier) {

        // 배속이 0 이하면 경과 경기 분이 늘지 않아 재생이 끝나지 않는다.
        if (speedMultiplier <= 0) {
            throw new IllegalArgumentException("speedMultiplier must be positive: " + speedMultiplier);
        }

        // 같은 경기를 두 번 틀면 이벤트가 두 번 나간다 — 중복 수신은 ingest가 걸러주지만 재생 자체를 막는다.
        if (runningReplayMap.containsKey(fixtureId)) {
            throw new IllegalStateException("Replay already running. fixtureId=" + fixtureId);
        }

        // 픽스처 파일을 찾을 정본 경기 번호를 읽는다 — 받은 건 내부 ID고, 파일 이름은 외부 번호다.
        Fixture fixture = fixtureRepository.findById(fixtureId)
                .orElseThrow(() -> new IllegalStateException("Fixture not found. fixtureId=" + fixtureId));
        String externalFixtureId = fixture.getExternalFixtureId();

        // 외부 번호로 이름 붙은 보관 픽스처 파일을 읽는다 — 업로드된 파일이 없으면 여기서 실패한다.
        JsonNode root = fixtureFileReader.read(externalFixtureId + ".json");

        /*
            1단계: 픽스처의 events 블록을 NormalizedEvent로 읽는다.
                - 픽스처가 이미 우리 모양이라 정규화가 없다. provider와 fixtureId만 이 경로가 강제한다.
                - externalEventId·eventType은 필수다. 비어 있거나 eventType이 EventType에 없는 이름이면 실패한다.
                - 선수·팀 번호와 minute은 숫자, 선수 이름과 정정 대상 키는 문자열이 아니면(없는 경우 포함) null로 둔다.
                - 뉴스 이벤트(D17)는 minute이 없어 재생 시작 뒤 첫 틱에 바로 나간다.
         */
        List<NormalizedEvent> replayEventList = root.path("events").valueStream()
                .map(item -> new NormalizedEvent(
                        providerKey(),
                        requiredText(item, "externalEventId"),
                        fixtureId,
                        item.path("externalPlayerId").isNumber() ? item.path("externalPlayerId").asLong() : null,
                        item.path("externalTeamId").isNumber() ? item.path("externalTeamId").asLong() : null,
                        item.path("playerName").isString() ? item.path("playerName").asString() : null,
                        EventType.valueOf(requiredText(item, "eventType")),
                        item.path("minute").isNumber() ? item.path("minute").asInt() : null,
                        item.path("supersedesExternalEventId").isString()
                                ? item.path("supersedesExternalEventId").asString() : null))
                .toList();

        /*
            FT에 저장할 최종 스탯(stats 블록)과 JSON에 명시한 평점 큐(ratingSnapshots 블록)를 함께 읽는다.
                - 블록이 없으면 빈 목록이다. 평점 스냅샷은 파일에 적힌 순서 그대로 큐가 된다.
         */
        List<StatLine> finalStatLineList =
                replayMatchStatProvider.readFromFixtureFile(externalFixtureId + ".json");
        List<ReplayRatingSnapshot> ratingSnapshotList =
                replayMatchStatProvider.readRatingSnapshotList(externalFixtureId + ".json");

        /*
            파일 읽기와 검증이 끝났으니 경기를 LIVE로 열고 저장한다.
                - SCHEDULED 경기는 LIVE로 바뀌고, 이미 LIVE인 경기(정지 뒤 다시 시작)는 그대로 둔다.
                - 그 밖의 상태(FINISHED·VOID 등)면 BusinessException으로 거절되어 재생 목록에 등록되지 않는다.
         */
        fixture.markLive();
        fixtureRepository.save(fixture);

        /*
            2단계: 재생 세션으로 등록한다.
                - 발사는 tick이 맡는다. 여기서 시작 시각만 찍어두면 경과 시간으로 경기 분을 환산할 수 있다.
                - 이벤트·평점 두 큐가 모두 끝날 때까지 재생 대상으로 유지하고, 끝나면 tick이 빼면서 최종 스탯 저장과 FT를 처리한다.
         */
        runningReplayMap.put(fixtureId, new ReplaySession(
                new ArrayDeque<>(replayEventList),
                new ArrayDeque<>(ratingSnapshotList),
                finalStatLineList,
                clock.instant(),
                speedMultiplier,
                replayEventList.size(),
                new AtomicInteger()));

        log.info("Replay started. fixtureId={}, events={}, speed={}, startedAt={}",
                fixtureId, replayEventList.size(), speedMultiplier, clock.instant());
    }

    /**
     * 리플레이를 정지한다.
     * <p>
     * 아직 발사되지 않은 이벤트·평점과 최종 스탯만 버린다 — 이미 ingest된 이벤트와 공급된 평점은 되돌리지 않는다
     * (과거를 지우면 그 과거에 반응한 봇 주문·체결이 설명 불가능해진다, S6).
     * <p>
     * 경기는 LIVE로 남고 최종 스탯 저장과 FT 처리도 하지 않는다. 같은 경기를 다시 {@link #start}하면
     * 처음부터 재생하며, 이미 저장된 이벤트와 이미 공급된 평점 스냅샷은 중복으로 걸러진다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminReplayController.stop}({@code POST /api/admin/replay/{fixtureId}/stop}).
     *
     * @param fixtureId 정지할 경기 ID
     */
    public void stop(long fixtureId) {

        // 재생 목록에서 빼면 다음 틱부터 이 경기를 돌지 않는다. 재생 중이 아니었으면 할 일이 없다.
        if (runningReplayMap.remove(fixtureId) == null) {
            return;
        }

        log.info("Replay stopped. fixtureId={}", fixtureId);
    }

    /**
     * 경기 하나의 현재 리플레이 재생 상태를 반환한다.
     * <p>
     * <b>호출하는 곳</b> — {@code AdminReplayController.getStatus}. 재생 중인 세션이 없으면 멈춤 상태를 돌려준다.
     */
    public AdminReplayResponse.Status getStatus(long fixtureId) {
        ReplaySession session = runningReplayMap.get(fixtureId);
        if (session == null) {
            return new AdminReplayResponse.Status(fixtureId, false, null, null, 0L, 0, 0);
        }

        // 재생 틱과 같은 환산 — 시작 뒤 흐른 실제 밀리초 × 배속 ÷ 60,000 = 경기 분(내림).
        long elapsedMatchMinute =
                Duration.between(session.startedAt(), clock.instant()).toMillis()
                        * session.speedMultiplier() / 60_000L;
        return new AdminReplayResponse.Status(
                fixtureId,
                true,
                session.speedMultiplier(),
                session.startedAt(),
                elapsedMatchMinute,
                session.processedEventCount().get(),
                session.totalEventCount()
        );
    }

    /**
     * 재생 중인 경기를 돌며 때가 된 평점을 봇에게 공급하고, 발사할 때가 된 이벤트를 ingest한다.
     * 두 큐가 모두 끝난 경기는 최종 스탯을 저장하고 FT를 처리한다.
     * <p>
     * 스레드를 직접 만들지 않고 Spring의 관리형 풀 하나({@code taskScheduler})를 쓴다 (§7.2) —
     * {@code BotEngine} 순회와 같은 방식이다. {@code fixedDelay}라 이 메서드는 겹쳐 돌지 않는다.
     * <p>
     * 이벤트 ingest 실패만 여기서 잡는다 — 이벤트 하나가 실패해도 남은 재생은 계속되어야 하기 때문이다.
     * 평점 공급·최종 스탯 저장·FT 처리의 예외는 이 메서드 밖으로 나가고, 이번 틱에서 아직 돌지 않은
     * 경기는 다음 틱에 처리된다.
     */
    @Scheduled(fixedDelay = TICK_MILLIS)
    public void tick() {

        runningReplayMap.forEach((fixtureId, session) -> {

            /*
                실제 경과 시간을 배속으로 늘려 지금 경기 몇 분인지 환산한다.
                    - 분 아래는 버린다. 12분 이벤트는 환산한 경기 시간이 12분을 채운 틱부터 나간다.
             */
            long elapsedMatchMinute =
                    Duration.between(session.startedAt(), clock.instant()).toMillis()
                            * session.speedMultiplier() / 60_000L;

            publishMinutes(fixtureId, elapsedMatchMinute);

            /*
                같은 시각이면 이벤트보다 평점이 먼저 도착하도록 평점 큐를 먼저 비운다.
                    - 한 틱 안에서는 때가 된 평점을 모두 공급한 뒤에 이벤트로 넘어간다.
                    - 여기서 난 예외는 잡지 않는다. 이미 꺼낸 스냅샷은 다시 공급하지 않는다.
             */
            while (isDue(session.pendingRatingSnapshotList().peek(), elapsedMatchMinute)) {
                ReplayRatingSnapshot ratingSnapshot =
                        session.pendingRatingSnapshotList().poll();
                // 바로 위에서 peek으로 확인했으니 비어 있을 수 없지만, 방어적으로 건너뛴다.
                if (ratingSnapshot == null) {
                    continue;
                }

                // 스냅샷 한 장의 선수 평점은 같은 수신 시각으로 넣는다 — 봇의 반응 지연은 이 시각부터 센다.
                Instant receivedAt = clock.instant();
                ratingSnapshot.statLineList().forEach(statLine -> botInputLifecycle.updateRating(
                        fixtureId,
                        statLine.externalPlayerId(),
                        statLine.externalTeamId(),
                        statLine.ratingMilliForBot(),
                        ratingSnapshot.ratingSnapshotId(),
                        receivedAt));
            }

            /*
                때가 된 이벤트를 픽스처에 적힌 순서대로 ingest한다.
                    - 앞에서부터 꺼내므로 맨 앞 이벤트의 때가 아직이면 뒤 이벤트도 함께 기다린다.
            */
            while (isDue(session.pendingEventList().peek(), elapsedMatchMinute)) {
                NormalizedEvent event = session.pendingEventList().peek();

                // 저장에 성공한 입력만 큐에서 제거한다. 실패한 입력은 다음 틱에서 같은 순서로 다시 시도한다.
                try {
                    eventIngestService.ingest(event);
                    session.pendingEventList().poll();
                    session.processedEventCount().incrementAndGet();
                } catch (RuntimeException exception) {
                    log.warn("Replay ingest failed. externalEventId={}", event.externalEventId(), exception);
                    break;
                }
            }

            /*
                이벤트·평점 두 큐가 모두 끝난 뒤 최종 스탯을 저장하고 FT를 처리한다.
                    - 최종 스탯 저장이나 FT 처리가 실패하면 세션을 유지해 다음 틱에 다시 시도한다.
                    - 저장과 FT가 모두 성공한 뒤에만 봇 메모리 정리와 세션 제거를 진행한다.
             */
            if (session.pendingEventList().isEmpty() && session.pendingRatingSnapshotList().isEmpty()) {
                // stats 블록이 없는 픽스처는 건너뛴다 — StatIngestService는 빈 목록을 실패로 처리한다.
                if (!session.finalStatLineList().isEmpty()) {
                    statIngestService.ingest(fixtureId, session.finalStatLineList());
                }
                // FT 처리는 경기를 FINISHED로 바꾸고 보유량 스냅샷을 만든다. 배당 지급은 정정 유예 뒤 정산이 맡는다.
                eventIngestService.onFullTime(fixtureId);
                botInputLifecycle.markFixtureClosing(fixtureId, clock.instant());
                runningReplayMap.remove(fixtureId);
                log.info("Replay finished. fixtureId={}", fixtureId);
            }
        });
    }

    /*
        PRIVATE
     */

    /**
     * 이벤트의 경기 분이 지금 경기 분 이하면 발사할 때가 됐다. 큐가 비어 {@code null}이면 때가 아니다.
     * 뉴스 이벤트(D17)는 minute이 없어 재생 시작 뒤 첫 틱에 바로 나간다.
     */
    private boolean isDue(NormalizedEvent event, long elapsedMatchMinute) {
        return event != null && (event.minute() == null || event.minute() <= elapsedMatchMinute);
    }

    /**
     * JSON 평점은 명시한 경기 분이 지금 경기 분 이하면 공급할 때가 됐다. 큐가 비어 {@code null}이면 때가 아니다.
     * 이벤트보다 먼저 공급하는 순서는 {@link #tick}이 정한다.
     */
    private boolean isDue(ReplayRatingSnapshot snapshot, long elapsedMatchMinute) {
        return snapshot != null && snapshot.minute() <= elapsedMatchMinute;
    }

    /**
     * 재생 중인 경기 하나의 상태.
     * <p>
     * {@code pendingEventList}는 아직 발사되지 않은 이벤트 큐다 — 앞에서 빼기 때문에
     * 픽스처에 적힌 순서가 그대로 발사 순서가 된다 (D31 결정론). 평점 큐도 같다.
     * 두 큐는 겹쳐 돌지 않는 {@link ReplayProvider#tick}만 꺼내므로 동시성 큐가 아닌 {@link ArrayDeque}로 둔다.
     *
     * @param pendingEventList          아직 ingest하지 않은 이벤트 큐
     * @param pendingRatingSnapshotList 아직 봇에게 공급하지 않은 평점 스냅샷 큐
     * @param finalStatLineList         두 큐가 끝나면 저장할 최종 스탯 (stats 블록이 없으면 빈 목록)
     * @param startedAt                 재생 시작 시각 — 경과 경기 분을 환산하는 기준
     * @param speedMultiplier           배속
     * @param totalEventCount            재생 시작 때 파일에 들어 있던 전체 이벤트 수
     * @param processedEventCount        ingest를 마친 이벤트 수
     */
    private record ReplaySession(
            Deque<NormalizedEvent> pendingEventList,
            Deque<ReplayRatingSnapshot> pendingRatingSnapshotList,
            List<StatLine> finalStatLineList,
            Instant startedAt,
            int speedMultiplier,
            int totalEventCount,
            AtomicInteger processedEventCount
    ) {
    }

    /** 이벤트의 필수 문자열 필드를 읽는다. 필드가 없거나 비어 있거나 공백뿐이면 재생을 시작하기 전에 실패시킨다. */
    private String requiredText(JsonNode item, String fieldName) {
        String value = item.path(fieldName).asString();
        if (value.isBlank()) {
            throw new IllegalStateException("Replay event field is missing: " + fieldName);
        }
        return value;
    }

    /** 경기별 관리자 리플레이 주소({@code /topic/admin/fixture/{fixtureId}/replay})로 경기 분({@code minutes})을 보낸다. */
    private void publishMinutes(long fixtureId, long minutes) {
        String destination = DESTINATION_PREFIX + fixtureId + DESTINATION_SUFFIX;
        messagingTemplate.convertAndSend(destination, minutes);
    }
}
