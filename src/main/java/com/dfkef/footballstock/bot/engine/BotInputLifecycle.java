package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import com.dfkef.footballstock.bot.domain.BotObservationType;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.EventSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.EventIncidentKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.FixtureTeamContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingObservation;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.WatermarkKey;
import com.dfkef.footballstock.bot.dto.PanicData;
import com.dfkef.footballstock.bot.repository.BotInputObservationRepository;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 봇 입력의 수신·메모리 관측·종료 후 보관과 정리를 담당한다.
 * <p>
 * <b>왜 있나</b> — 라이브 평점은 DB에 저장하지 않고 provider가 메모리로만 넘긴다. 받은 평점, 봇별로 이미 본 입력,
 * 경기별 워터마크, FT 뒤 언제 지울지처럼 틱을 넘어 살아 있는 메모리 상태를 이 클래스 하나가 소유한다.
 * 그래서 {@code BotContextFactory}는 상태 없이 조회·선택·조립만 한다.
 * <p>
 * 공급자는 평점을 추가하고 FT/VOID를 알린다. BotContextFactory는 불변 복사본을 읽으며,
 * 영속 판단의 관측 확정은 OrderService의 DB 커밋 뒤에만 반영한다.
 * 전체 활성 봇의 종료 입력 정리는 BotEngine.tick에서 요청한다.
 * DB 주문 근거·워터마크·배당 자료는 삭제하거나 갱신하지 않는다.
 * <p>
 * <b>입력의 생애</b>
 * <ol>
 *   <li>수신 — provider가 {@link #updateRating}으로 평점을 넣는다.</li>
 *   <li>노출 — Factory가 틱마다 {@link #snapshotRatings} 복사본을 읽는다. 기존 메모리 경로({@code BotContextFactory.create})는
 *       {@link #observeRating}·{@link #recordEvent}로 그 자리에서 "본 것"으로 기록하고,
 *       모멘텀·패닉은 판단이 커밋된 뒤 {@link #markRatingObserved}로 기록한다.</li>
 *   <li>종료 — FT면 {@link #markFixtureClosing}으로 5분 보관을 걸고, {@link #clearExpiredClosingFixtures}가
 *       보관 시간과 대상 봇 관측이 모두 끝난 경기를 {@link #clearFixture}로 지운다. VOID는 바로 지운다.</li>
 * </ol>
 * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler}·{@code ReplayProvider}·{@code ManualMatchStatProvider}(수신·종료),
 * {@code BotContextFactory}(노출), {@code BotEngine}(종료 정리), {@code BotOrderService}(판단 커밋 뒤 관측 확정).
 */
@Component
@RequiredArgsConstructor
public class BotInputLifecycle {

    /**
     * FT 뒤 평점 메모리를 남겨 두는 시간.
     * 기본 봇의 최대 지연 120초 + 지터 최대 59초에 실행 지연 여유를 더한다.
     * 시간이 지나도 대상 봇이 미관측한 입력은 남긴다. 배당용 DB 스탯·FT 보유량은 별개다.
     */
    private static final Duration CLOSED_FIXTURE_RETENTION = Duration.ofMinutes(5);

    private static final int INITIAL_BUY_RATING_UPPER_BOUND_MILLI = 7_500;  // 경기 첫 평점을 보기 전 매수 평점 상한(워터마크) 기본값(평점 7.5)
    private static final int INITIAL_SELL_RATING_LOWER_BOUND_MILLI = 6_000;  // 경기 첫 평점을 보기 전 매도 평점 하한(워터마크) 기본값(평점 6.0)

    private final BotInputObservationRepository observationRepository;
    private final Clock clock;
    private Instant startedAt;  // 기동 시각. 이보다 먼저 받은 이벤트는 어떤 봇에게도 노출하지 않는다

    /// 봇별로 이미 본 이벤트 ID를 저장한다.
    private final Map<Long, Set<Long>> seenEventIdSetMap = new ConcurrentHashMap<>();

    /// 봇별 경기 사건에 이미 본 provider를 저장해 다른 provider의 재수신에만 반응하지 않는다.
    private final Map<Long, Map<EventIncidentKey, Set<String>>> seenEventIncidentProviderSetMap =
            new ConcurrentHashMap<>();

    /// 경기·선수·스냅샷별로 수신한 평점을 저장한다.
    private final Map<RatingKey, RatingSnapshot> ratingMap = new ConcurrentHashMap<>();

    /// 봇별로 이미 본 평점 스냅샷 키를 저장한다.
    private final Map<Long, Set<RatingKey>> seenRatingKeySetMap = new ConcurrentHashMap<>();

    /// 봇별로 첫 평점을 이미 본 경기 ID를 저장한다.
    private final Map<Long, Set<Long>> baselineRatingFixtureIdSetMap = new ConcurrentHashMap<>();

    /// 봇별로 마지막 평점에서 확인한 경기·팀 정보를 저장한다.
    private final Map<Long, FixtureTeamContext> fixtureTeamContextMap = new ConcurrentHashMap<>();

    /// 종료 경기별로 평점 관련 메모리를 정리할 시각을 저장한다.
    private final Map<Long, Instant> closingFixtureCleanupAtMap = new ConcurrentHashMap<>();

    /// 봇·경기별로 매수 판단에 쓸 최고 평점(×1,000)을 저장한다.
    private final Map<WatermarkKey, Integer> buyRatingUpperBoundMilliMap = new ConcurrentHashMap<>();

    /// 봇·경기별로 매도 판단에 쓸 최저 평점(×1,000)을 저장한다.
    private final Map<WatermarkKey, Integer> sellRatingLowerBoundMilliMap = new ConcurrentHashMap<>();

    /// 선수별로 최근 틱의 기준가 이력을 저장한다.
    private final Map<Long, Deque<Long>> referencePriceHistoryMap = new HashMap<>();


    /**
     * 의존성 주입이 끝난 뒤 봇 이벤트의 노출 하한 시각을 고정한다.
     * 메모리 관측은 재시작하면 사라지므로, DB에 남아 있던 옛 사건에 기존 메모리 경로가 다시 반응하지 않게 기동 시각을 하한으로 쓴다.
     * 쓰는 곳: {@link #startedAt()} → {@code BotContextFactory.create}(5단계).
     */
    @PostConstruct
    public void initialize() {
        startedAt = clock.instant();
    }

    /**
     * provider가 받은 선수 팀·평점 스냅샷을 봇 반응용 메모리 이력에 추가한다.
     * <p>
     * 키는 경기·선수·스냅샷 ID 조합이다. 같은 키가 다시 오면 최초 값만 유지한다.
     * FT 뒤 정리 대기 상태가 된 경기에는 새 스냅샷을 추가하지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler.pollLiveFixtures}(경기 트랜잭션 커밋 뒤), {@code ReplayProvider.tick},
     * {@code ManualMatchStatProvider.submitStats}.
     *
     * @param fixtureId 내부 경기 ID
     * @param externalPlayerId API 공급자의 선수 번호
     * @param externalTeamId 해당 스냅샷에서 선수가 속한 팀 번호
     * @param ratingMilli 선수 평점 × 1,000. 평점이 없으면 {@code null}
     * @param ratingSnapshotId 같은 외부 스냅샷을 식별하는 결정론적 자연키
     * @param receivedAt provider가 이 스냅샷을 받은 시각
     */
    public void updateRating(
            long fixtureId,
            long externalPlayerId,
            Long externalTeamId,
            Integer ratingMilli,
            String ratingSnapshotId,
            Instant receivedAt
    ) {
        if (ratingSnapshotId == null || ratingSnapshotId.isBlank()) {
            throw new IllegalArgumentException("ratingSnapshotId is required");
        }
        if (closingFixtureCleanupAtMap.containsKey(fixtureId)) {
            return;
        }

        RatingKey key = new RatingKey(fixtureId, externalPlayerId, ratingSnapshotId);
        ratingMap.putIfAbsent(key, new RatingSnapshot(externalTeamId, ratingMilli, receivedAt));
    }

    /**
     * FT 뒤 마지막 평점 스냅샷을 최소 5분 유지하고 정리 대상으로 표시한다.
     * <p>
     * FT 트랜잭션이 끝나자마자 지우면 반응 지연과 지터가 있는 봇은 마지막 평점을 한 번도
     * 보지 못할 수 있다. 실제 제거는 이후 {@code BotEngine.tick}이 시작될 때
     * 보존 시각과 모든 활성 대상 봇의 관측 완료를 함께 확인하면서 수행한다.
     * 단일 봇의 접수 재검증은 전체 대상 목록을 모르므로 입력 정리를 하지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler}(FT), {@code ReplayProvider.tick}(재생 끝),
     * {@code ManualMatchStatProvider.markFixtureClosing}(수기 FT).
     *
     * @param fixtureId 종료된 내부 경기 ID
     * @param finishedAt 마지막 스냅샷을 받은 폴링 회차의 고정 시각
     */
    public void markFixtureClosing(long fixtureId, Instant finishedAt) {
        closingFixtureCleanupAtMap.putIfAbsent(fixtureId, finishedAt.plus(CLOSED_FIXTURE_RETENTION));
    }

    /**
     * 경기 하나에 속한 평점·노출 기록·워터마크를 봇 메모리에서 즉시 제거한다.
     * <p>
     * 마지막 평점을 노출할 필요가 없는 {@code VOID} 경기와, FT 보존 시간·대상 관측이 끝난 경기에
     * 사용한다. DB의 경기·이벤트·스탯 행은 삭제하지 않는다.
     * <p>
     * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler}({@code VOID} 응답), {@code clearExpiredClosingFixtures}(보존 시간이 끝난 경기).
     *
     * @param fixtureId 메모리 상태를 제거할 내부 경기 ID
     */
    public void clearFixture(long fixtureId) {
        ratingMap.keySet().removeIf(key -> key.fixtureId() == fixtureId);
        seenRatingKeySetMap.values().forEach(seen -> seen.removeIf(key -> key.fixtureId() == fixtureId));
        baselineRatingFixtureIdSetMap.values().forEach(fixtureIdSet -> fixtureIdSet.remove(fixtureId));
        seenEventIncidentProviderSetMap.values().forEach(
                incidentProviderSet -> incidentProviderSet.keySet()
                        .removeIf(key -> key.fixtureId() == fixtureId));
        fixtureTeamContextMap.entrySet().removeIf(
                entry -> entry.getValue().fixtureId() == fixtureId);
        buyRatingUpperBoundMilliMap.keySet().removeIf(key -> key.fixtureId() == fixtureId);
        sellRatingLowerBoundMilliMap.keySet().removeIf(key -> key.fixtureId() == fixtureId);
        closingFixtureCleanupAtMap.remove(fixtureId);
    }

    /**
     * 판단 DB 커밋 뒤에만 메모리 관측을 확정한다. 주문 접수 성공과 입력 소비는 구분한다.
     * <p>
     * 종료 경기 정리({@link #fixtureObserved})가 이 메모리 표시를 먼저 보고, 없을 때만 DB 관측을 확인한다. 평점이 없던 판단은 할 일이 없다.
     * 사건은 여기서 기록하지 않는다 — 모멘텀·패닉 경로는 사건을 DB 관측({@code bot_input_observation})으로만 거른다.
     * <b>호출하는 곳</b> — {@code BotOrderService.evaluateBotDecision}의 커밋 후 콜백.
     *
     * @param context 방금 커밋된 판단에 쓴 컨텍스트. 패닉 입력의 경기·평점 스냅샷 ID를 읽는다
     */
    public void markRatingObserved(BotContext context) {
        PanicData.Input input = context.panicInput();
        if (input == null || input.fixtureId() == null || input.ratingSnapshotId() == null) return;

        seenRatingKeySetMap.computeIfAbsent(context.botMemberId(), ignored -> ConcurrentHashMap.newKeySet())
                .add(new RatingKey(input.fixtureId(), context.externalPlayerId(), input.ratingSnapshotId()));
    }

    /**
     * 보존 시각이 지난 종료 경기의 메모리 상태를 {@link #clearFixture}로 비운다. 호출: {@code BotEngine.tick}(전체 틱 시작).
     * <p>
     * 보존 시각이 지났어도, 활성 패닉 봇 중 그 경기의 평점을 아직 관측하지 않은 봇이 있으면 남긴다({@link #fixtureObserved}).
     * "모든 대상 봇이 봤는지"는 전체 활성 봇 목록이 있어야 알 수 있어서 단일 봇 접수 재검증에서는 부르지 않는다.
     *
     * @param now 틱 시각. 보존 시각이 이 시각 이하인 경기가 후보다
     * @param activeBots 이번 틱의 활성 봇 전체. {@code null}이면 빈 목록으로 본다
     */
    public void clearExpiredClosingFixtures(Instant now, List<BotConfig> activeBots) {
        closingFixtureCleanupAtMap.entrySet().stream()
                .filter(entry -> !entry.getValue().isAfter(now))
                .filter(entry -> fixtureObserved(entry.getKey(), activeBots == null ? List.of() : activeBots))
                .map(Map.Entry::getKey)
                .toList()
                .forEach(this::clearFixture);
    }

    /**
     * Factory의 이번 틱에 사용할 수신 평점을 불변 복사본으로 제공한다.
     * 틱 도중 provider가 평점을 더 넣어도 이번 틱의 봇들은 같은 평점 목록을 본다. 호출: {@code BotContextFactory.loadTickSnapshot}.
     */
    Map<RatingKey, RatingSnapshot> snapshotRatings() {
        return Map.copyOf(ratingMap);
    }

    /** Factory의 미관측 평점 선택에 사용할 봇별 관측 키의 불변 복사본이다. 호출: {@code BotContextFactory.create}. */
    Set<RatingKey> seenRatings(long botId) {
        return Set.copyOf(seenRatingKeySetMap.getOrDefault(botId, Set.of()));
    }

    /** 기존 메모리 경로의 이벤트 노출 하한이다. 서버 기동 전에 받은 사건에는 반응하지 않는다. 호출: {@code BotContextFactory.create}. */
    Instant startedAt() {
        return startedAt;
    }

    /**
     * 기존 메모리 경로의 평점 관측과 팀 문맥·워터마크를 한곳에서 갱신한다.
     * 영속 모멘텀·패닉 경로에서는 호출하지 않으며, 그 관측은 DB 커밋 뒤 markRatingObserved로 확정한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>이번에 볼 평점이 있으면 그 경기·팀을 이 봇의 현재 문맥으로 바꾸고, 없으면 직전 문맥을 이어 쓴다.</li>
     *   <li>문맥 경기의 워터마크를 읽는다(없으면 초기값 7.5·6.0).</li>
     *   <li>새 평점이면 본 것으로 기록하고, 그 경기의 첫 평점이면 워터마크를 그 평점으로 세운다(기준선만, 주문 없음).</li>
     *   <li>다음 틱을 위해 매수 워터마크는 최고 평점, 매도 워터마크는 최저 평점으로 갱신한다.</li>
     * </ol>
     * 돌려주는 워터마크는 갱신 전 값이다 — 전략은 "이미 주문한 계단"과 지금 평점의 차이만 새로 주문한다.
     * <b>호출하는 곳</b> — {@code BotContextFactory.create}.
     *
     * @param key 이번에 노출할 평점 키. 없으면 {@code null}
     * @param currentRating {@code key}의 평점 값. 없으면 {@code null}
     * @return 경기·팀 문맥, 이번 평점, 갱신 전 매수·매도 워터마크
     */
    RatingObservation observeRating(long botId, RatingKey key, RatingSnapshot currentRating) {
        /*
            1단계: 이 봇의 현재 경기·팀 문맥을 정한다.
                  이번에 새로 볼 평점이 없으면 직전에 본 평점의 경기·팀을 이어서 쓴다
         */
        FixtureTeamContext fixtureTeamContext = key == null
                ? fixtureTeamContextMap.get(botId)
                : new FixtureTeamContext(key.fixtureId(), currentRating.externalTeamId());

        if (key != null) {
            fixtureTeamContextMap.put(botId, fixtureTeamContext);
        }

        Long currentFixtureId = fixtureTeamContext == null ? null : fixtureTeamContext.fixtureId();

        /*
            2단계: 그 경기의 갱신 전 워터마크와 이번 평점 값을 읽는다.
                  평점 워터마크는 실제 노출 때만 전진한다. 서버 기동 뒤 각 경기의 첫 스냅샷은
                  기준선만 세워 주문을 내지 않는다. 이후 스냅샷은 Context에는 갱신 전 값을 담고,
                  다음 Context를 위해 지금 값을 기록한다.
         */
        WatermarkKey watermarkKey =
                currentFixtureId == null
                        ? null
                        : new WatermarkKey(botId, currentFixtureId);

        int buyRatingUpperBoundMilli =
                watermarkKey == null
                        ? INITIAL_BUY_RATING_UPPER_BOUND_MILLI
                        : buyRatingUpperBoundMilliMap.getOrDefault(watermarkKey, INITIAL_BUY_RATING_UPPER_BOUND_MILLI);

        int sellRatingLowerBoundMilli =
                watermarkKey == null
                        ? INITIAL_SELL_RATING_LOWER_BOUND_MILLI
                        : sellRatingLowerBoundMilliMap.getOrDefault(watermarkKey, INITIAL_SELL_RATING_LOWER_BOUND_MILLI);

        Integer ratingMilli =
                currentRating == null
                        ? null
                        : currentRating.ratingMilli();

        /*
            3단계: 새 평점은 노출과 동시에 본 것으로 기록하고, 다음 Context를 위해 워터마크를 지금 평점까지 옮긴다
         */
        if (key != null) {
            seenRatingKeySetMap.computeIfAbsent(botId, ignored -> ConcurrentHashMap.newKeySet()).add(key);

            if (ratingMilli != null && watermarkKey != null) {
                // Set.add가 참이면 이 봇이 이 경기의 평점을 처음 본 것이다.
                boolean isBaseline = baselineRatingFixtureIdSetMap
                        .computeIfAbsent(botId, ignored -> ConcurrentHashMap.newKeySet())
                        .add(currentFixtureId);
                if (isBaseline) {
                    buyRatingUpperBoundMilli = ratingMilli;
                    sellRatingLowerBoundMilli = ratingMilli;
                }

                buyRatingUpperBoundMilliMap.put(watermarkKey, Math.max(buyRatingUpperBoundMilli, ratingMilli));
                sellRatingLowerBoundMilliMap.put(watermarkKey, Math.min(sellRatingLowerBoundMilli, ratingMilli));
            }
        }

        /*
            4단계: Context에는 갱신 전 워터마크를 돌려준다.
                  이 경기의 첫 평점이었다면 그 평점이 기준선으로 담긴다
         */
        return new RatingObservation(fixtureTeamContext, ratingMilli, buyRatingUpperBoundMilli, sellRatingLowerBoundMilli);
    }

    /** 이미 노출한 사건이면 Factory에서 다시 선택하지 않는다. 호출: {@code BotContextFactory.create}. */
    boolean hasSeenEvent(long botId, long eventId) {
        return seenEventIdSetMap.getOrDefault(botId, Set.of()).contains(eventId);
    }

    /**
     * 다른 공급자 또는 공급자 정보 없이 재수신된 동일 사건인지 확인한다.
     * 같은 공급자가 같은 분에 같은 사건을 또 보내면(예: 한 선수의 두 골) 중복이 아니다. 경기 없는 뉴스는 비교하지 않는다.
     * 호출: {@code BotContextFactory.create}.
     */
    boolean isDuplicateIncident(long botId, EventSnapshot event) {
        if (event.fixtureId() == null) {
            return false;
        }
        Set<String> providers = seenEventIncidentProviderSetMap.getOrDefault(botId, Map.of())
                .get(EventIncidentKey.from(event));
        return providers != null
                && (event.provider() == null || !providers.contains(event.provider()));
    }

    /** 노출되거나 중복으로 확인된 사건의 ID와 공급자를 기존 메모리 관측에 기록한다. 호출: {@code BotContextFactory.create}. */
    void recordEvent(long botId, EventSnapshot event) {
        // 사건 ID는 항상 기록한다.
        seenEventIdSetMap.computeIfAbsent(botId, ignored -> ConcurrentHashMap.newKeySet()).add(event.eventId());

        // 경기 사건이면 같은 사건을 보낸 공급자도 기록한다. 경기 없는 뉴스는 중복 비교를 하지 않는다.
        if (event.fixtureId() != null) {
            Map<EventIncidentKey, Set<String>> incidents = seenEventIncidentProviderSetMap
                    .computeIfAbsent(botId, ignored -> new ConcurrentHashMap<>());
            Set<String> providers = incidents.computeIfAbsent(
                    EventIncidentKey.from(event), ignored -> ConcurrentHashMap.newKeySet());

            if (event.provider() != null) {
                providers.add(event.provider());
            }
        }
    }

    /**
     * 타이머는 정리 후보만 만든다. 대상 봇의 마지막 입력 관측이 끝나야 메모리를 비운다.
     * <p>
     * 평점에 반응하는 패닉 봇만 본다. 그 경기에 담당 선수 평점이 남아 있는데 메모리 표시도, DB 관측도 없는 봇이 하나라도 있으면 거짓이다.
     * 호출: {@link #clearExpiredClosingFixtures}.
     */
    private boolean fixtureObserved(long fixtureId, List<BotConfig> activeBots) {
        for (BotConfig bot : activeBots) {
            // 평점에 반응하는 패닉 봇만 본다.
            if (bot.getStrategy() != BotStrategyType.PANIC) {
                continue;
            }

            /*
                그 경기에 담당 선수 평점이 남아 있는데
                메모리 표시도, DB 관측도 없으면 아직 마지막 평점을 못 본 봇이다
             */
            Set<RatingKey> seen = seenRatingKeySetMap.getOrDefault(bot.getBotId(), Set.of());
            for (RatingKey key : ratingMap.keySet()) {
                if (key.fixtureId() == fixtureId
                        && Objects.equals(key.externalPlayerId(), bot.getPlayer().getExternalPlayerId())
                        && !seen.contains(key)
                        && !observationRepository.existsByBotIdAndInputKindAndInputKey(
                                bot.getBotId(), BotObservationType.RATING, key.observationKey())) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * 선수별 기준가를 현재 틱에 한 번 추가하고 필요한 lookback 길이만 남긴다.
     * <p>
     * 이번 틱에 없는 선수의 이력은 지운다. 이력 Map이 일반 {@code HashMap}이라 {@code synchronized}로 한 번에 한 스레드만 고친다.
     * <b>호출하는 곳</b> — {@code BotContextFactory.loadTickSnapshot}(활성 봇이 없으면 빈 Map으로 불러 이력을 비운다).
     *
     * @param referencePriceMap 선수별 이번 틱 기준가
     * @param retainedPriceCount 선수마다 남길 최근 기준가 개수(가장 긴 lookback + 1)
     * @return 선수별 기준가 이력의 불변 복사본(오래된 순)
     */
    synchronized Map<Long, List<Long>> captureReferencePriceHistory(
            Map<Long, Long> referencePriceMap,
            int retainedPriceCount
    ) {
        /*
            1단계: 이번 틱에 없는 선수의 이력은 지운다
         */
        referencePriceHistoryMap.keySet().retainAll(referencePriceMap.keySet());

        /*
            2단계: 선수마다 이번 기준가를 뒤에 붙이고, 남길 개수를 넘는 오래된 값은 앞에서 버린다.
                  틱 도중 이력이 바뀌어도 이번 틱 봇들이 같은 값을 보도록 복사본을 담는다
         */
        Map<Long, List<Long>> snapshotMap = new HashMap<>();
        referencePriceMap.forEach((playerId, referencePricePt) -> {
            Deque<Long> priceHistory = referencePriceHistoryMap.computeIfAbsent(
                    playerId, ignored -> new ArrayDeque<>());
            priceHistory.addLast(referencePricePt);

            while (priceHistory.size() > retainedPriceCount) {
                priceHistory.removeFirst();
            }

            snapshotMap.put(playerId, List.copyOf(priceHistory));
        });

        return Map.copyOf(snapshotMap);
    }
}
