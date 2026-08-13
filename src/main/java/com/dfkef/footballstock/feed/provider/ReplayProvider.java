package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.service.EventIngestService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
 * 픽스처 파일은 {@code ReplayBasedSyncService}·{@code ReplayFixtureOddsProvider}와 같은
 * {@code resources/replay/} 아래에 있고, 파일 이름은 {@code {externalFixtureId}.json}이다 —
 * 재생은 내부 fixture ID로 시작되므로 이름 규칙이 있어야 파일을 찾을 수 있다.
 * {@code events} 블록은 {@link NormalizedEvent}와 필드가 1:1이라 정규화 없이 그대로 읽는다.
 * API 원본을 우리 모양으로 옮기는 일은 픽스처를 만들 때 한 번 끝낸다 (재생은 결정론이어야 한다, D31).
 *
 * <pre>
 * {
 *   "externalFixtureId": "1208037",
 *   "odds": { ... },
 *   "events": [
 *     {"externalEventId": "1208037|12|GOAL", "minute": 12, "eventType": "GOAL",
 *      "externalPlayerId": 1100, "playerName": "E. Haaland", "supersedesExternalEventId": null}
 *   ]
 * }
 * </pre>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReplayProvider implements MatchEventProvider {

    private final FixtureRepository fixtureRepository;
    private final EventIngestService eventIngestService;
    private final ReplayMatchStatProvider replayMatchStatProvider;
    private final BotContextFactory botContextFactory;
    private final ReplayFixtureFileReader fixtureFileReader;
    private final Clock clock;

    /** 재생 틱 주기(ms). 30배속이면 경기 1분이 2초라 이 주기로 충분하다. */
    private static final long TICK_MILLIS = 1_000L;

    /** 재생 중인 경기 — {@link #tick}이 순회하고 {@link #stop}이 꺼낸다. */
    private final Map<Long, ReplaySession> runningReplayMap = new ConcurrentHashMap<>();

    @Override
    public String providerKey() {
        return "REPLAY";
    }

    /**
     * 리플레이를 시작한다.
     * <p>
     * 여기서는 재생할 이벤트를 큐에 담아 등록만 하고, 실제 발사는 {@link #tick}이 한다 —
     * {@code 12분} 이벤트는 30배속에서 시작 24초 뒤 틱에 ingest된다. 발사 순서는 픽스처
     * 순서 그대로라 같은 픽스처는 같은 재생이 된다 (D31).
     *
     * @param fixtureId      재생할 경기 ID
     * @param speedMultiplier 배속 (예: {@code 30}이면 30배속)
     */
    public void start(long fixtureId, int speedMultiplier) {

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

        JsonNode root = fixtureFileReader.read(externalFixtureId + ".json");

        /*
            1단계: 픽스처의 events 블록을 NormalizedEvent로 읽는다.
                - 픽스처가 이미 우리 모양이라 정규화가 없다. provider와 fixtureId만 이 경로가 강제한다.
                - 뉴스 이벤트(D17)는 minute이 없어 재생 시작과 동시에 나간다.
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

        // 경기를 LIVE로 열고, 시작 시점의 팀 정보를 봇용 평점 맵에 먼저 공급한다.
        fixture.markLive();
        fixtureRepository.save(fixture);
        Instant receivedAt = clock.instant();
        replayMatchStatProvider.readFromFixtureFile(externalFixtureId + ".json")
                .forEach(statLine -> botContextFactory.updateRating(
                        fixtureId,
                        statLine.externalPlayerId(),
                        statLine.externalTeamId(),
                        null,
                        receivedAt
                ));

        /*
            2단계: 재생 세션으로 등록한다.
                - 발사는 tick이 맡는다. 여기서 시작 시각만 찍어두면 경과 시간으로 경기 분을 환산할 수 있다.
         */
        runningReplayMap.put(fixtureId,
                new ReplaySession(new ArrayDeque<>(replayEventList), clock.instant(), speedMultiplier));

        log.info("Replay started. fixtureId={}, events={}, speed={}, startedAt={}",
                fixtureId, replayEventList.size(), speedMultiplier, clock.instant());
    }

    /**
     * 리플레이를 정지한다.
     * <p>
     * 아직 발사되지 않은 이벤트만 버린다 — 이미 ingest된 이벤트는 되돌리지 않는다
     * (과거를 지우면 그 과거에 반응한 봇 주문·체결이 설명 불가능해진다, S6).
     *
     * @param fixtureId 정지할 경기 ID
     */
    public void stop(long fixtureId) {

        if (runningReplayMap.remove(fixtureId) == null) {
            return;
        }

        log.info("Replay stopped. fixtureId={}", fixtureId);
    }

    /**
     * 재생 중인 경기를 돌며 발사할 때가 된 이벤트를 ingest한다.
     * <p>
     * 스레드를 직접 만들지 않고 Spring의 관리형 풀 하나를 쓴다 (§7.2) —
     * {@code BotEngine} 순회와 같은 방식이다. 이벤트 하나가 실패해도 남은 재생은
     * 계속되어야 하므로 여기서 잡는다.
     */
    @Scheduled(fixedDelay = TICK_MILLIS)
    public void tick() {

        runningReplayMap.forEach((fixtureId, session) -> {

            // 실제 경과 시간을 배속으로 늘려 지금 경기 몇 분인지 환산한다.
            long elapsedMatchMinute =
                    Duration.between(session.startedAt(), clock.instant()).toMillis()
                            * session.speedMultiplier() / 60_000L;

            while (isDue(session.pendingEventList().peek(), elapsedMatchMinute)) {
                NormalizedEvent event = session.pendingEventList().poll();
                if (event == null) {
                    log.warn("Replay event is null. fixtureId={}", fixtureId);
                    continue;
                }

                try {
                    eventIngestService.ingest(event);
                } catch (RuntimeException exception) {
                    log.warn("Replay ingest failed. externalEventId={}", event.externalEventId(), exception);
                }
            }

            // 남은 이벤트가 없으면 순회 대상에서 뺀다. 정지는 stop()과 같은 자리다.
            if (session.pendingEventList().isEmpty()) {
                runningReplayMap.remove(fixtureId);
                try {
                    eventIngestService.onFullTime(fixtureId);
                } finally {
                    botContextFactory.clearFixture(fixtureId);
                }
                log.info("Replay finished. fixtureId={}", fixtureId);
            }
        });
    }

    /** 뉴스 이벤트(D17)는 minute이 없어 재생 시작과 동시에 나간다. */
    private boolean isDue(NormalizedEvent event, long elapsedMatchMinute) {
        return event != null && (event.minute() == null || event.minute() <= elapsedMatchMinute);
    }

    /**
     * 재생 중인 경기 하나의 상태.
     * <p>
     * {@code pendingEventList}는 아직 발사되지 않은 이벤트 큐다 — 앞에서 빼기 때문에
     * 픽스처에 적힌 순서가 그대로 발사 순서가 된다 (D31 결정론).
     */
    private record ReplaySession(Deque<NormalizedEvent> pendingEventList,
                                 Instant startedAt,
                                 int speedMultiplier) {
    }

    private String requiredText(JsonNode item, String fieldName) {
        String value = item.path(fieldName).asString();
        if (value.isBlank()) {
            throw new IllegalStateException("Replay event field is missing: " + fieldName);
        }
        return value;
    }
}
