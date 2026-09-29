package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.EventSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.PlayerAlphaKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.strategy.BotExpectationCalculator;
import com.dfkef.footballstock.bot.strategy.BotStrategy;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import jakarta.annotation.PostConstruct;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 봇 엔진 한 틱의 공통 데이터를 한 번 읽고, 봇별 반응 지연을 적용해 {@link BotContext}를 만든다.
 * <p>
 * {@link #loadTickSnapshot(List)}는 지갑·재고·가격·이벤트·평점을 공통 스냅샷으로 묶는다.
 * {@link #create(BotConfig, TickSnapshot)}는 그 스냅샷에서 봇 하나가 이번 틱에 볼 수 있는
 * 데이터만 골라낸다. 이렇게 나누면 봇 수만큼 같은 DB 조회를 반복하지 않는다.
 * <p>
 * 이벤트와 평점의 노출 여부, 평점 워터마크는 틱 사이에 이어져야 하므로 이 Factory의
 * 메모리 상태로 관리한다. 종료 경기의 평점 상태는 마지막 반응 시간을 보장한 뒤 제거한다.
 * <p>
 * <b>호출하는 곳</b>
 * <ul>
 *   <li>{@code loadTickSnapshot}·{@code create}: {@code BotEngine.tick}</li>
 *   <li>{@code updateRating}: {@code LiveEventPollingScheduler}(API 폴링), {@code ReplayProvider.tick}(리플레이 평점 큐),
 *       {@code ManualMatchStatProvider.submitStats}(관리자 입력)</li>
 *   <li>{@code markFixtureClosing}: 같은 세 경로의 FT 처리 뒤</li>
 *   <li>{@code clearFixture}: {@code LiveEventPollingScheduler}({@code VOID} 응답), 보존 시간이 끝난 경기(이 클래스)</li>
 * </ul>
 * <p>
 * 메모리 상태는 서버를 재시작하면 사라진다. {@link #initialize}가 기동 시각을 노출 하한으로 잡아 재시작 전 이벤트에 다시 반응하지 않게 한다.
 */
@Component
@RequiredArgsConstructor
public class BotContextFactory {

    private static final int JITTER_RANGE_SECONDS = 60;  // 봇·입력마다 0~59초의 결정론적 지터
    /**
     * FT 뒤 평점 메모리를 남겨 두는 시간.
     * 기본 봇의 최대 지연 120초 + 지터 최대 59초에 실행 지연 여유를 더한다.
     * 지연 설정을 늘리면 이 보존 시간도 함께 검토한다. 배당용 DB 스탯은 정리하지 않는다.
     */
    private static final Duration CLOSED_FIXTURE_RETENTION = Duration.ofMinutes(5);
    private static final String LOOKBACK_TICKS_PARAM = "lookbackTicks";
    private static final int INITIAL_BUY_WATERMARK_MILLI = 7_500;  // 경기 첫 평점을 보기 전 매수 워터마크 기본값(평점 7.5)
    private static final int INITIAL_SELL_WATERMARK_MILLI = 6_000;  // 경기 첫 평점을 보기 전 매도 워터마크 기본값(평점 6.0)
    private static final long INITIAL_ES_RELATIVE_MILLI = 1_000L;  // 상장 시점 상대 기대치 E[s] = 1.0
    private static final long MIN_ES_RELATIVE_MILLI = 200L;  // E[s] 하한 0.2

    private final PlayerMatchEventRepository eventRepository;
    private final DividendPayoutRepository dividendPayoutRepository;
    private final TradeRepository tradeRepository;
    private final HoldingRepository holdingRepository;
    private final WalletRepository walletRepository;
    private final MarketConfigService marketConfigService;
    private final BotExpectationCalculator botExpectationCalculator;
    private final ObjectMapper objectMapper;    // 전략 JSON 파라미터 파서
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
    private final Map<WatermarkKey, Integer> buyWatermarkMilliMap = new ConcurrentHashMap<>();

    /// 봇·경기별로 매도 판단에 쓸 최저 평점(×1,000)을 저장한다.
    private final Map<WatermarkKey, Integer> sellWatermarkMilliMap = new ConcurrentHashMap<>();

    /// 선수별로 최근 틱의 기준가 이력을 저장한다.
    private final Map<Long, Deque<Long>> referencePriceHistoryMap = new HashMap<>();

    /** 의존성 주입이 끝난 뒤 봇 이벤트의 노출 하한 시각을 고정한다. */
    @PostConstruct
    public void initialize() {
        startedAt = clock.instant();
    }

    /**
     * 한 틱에서 모든 봇이 공유할 지갑·재고·현재 기준가·틱 가격 이력·활성 이벤트와 E[s]를 읽는다.
     * E[s]는 정산 경기·활성 뉴스 이력을 T0에 고정한 시각 기준으로 한 번만 fold한다.
     * <p>
     * 이 메서드가 만든 스냅샷의 {@code now}를 모든 봇이 공유하므로, 같은 틱 안에서
     * 시각이 흐르더라도 반응 지연 판정 결과가 달라지지 않는다.
     * <p>
     * <b>흐름</b> — 보존 시간이 끝난 경기 정리 → 수수료율 → 지갑·재고 → 선수별 최근 체결가(없으면 상장가) → 기준가 이력 누적
     * → VALUE 봇 E[s] fold → 활성 이벤트 평탄화 → 봇별 자산 스냅샷.
     *
     * @param activeBotList 이번 틱에 평가할 활성 봇 목록
     * @return 봇별 {@link #create(BotConfig, TickSnapshot)}가 DB 재조회 없이 사용할 공통 입력
     */
    @Transactional(readOnly = true)
    public TickSnapshot loadTickSnapshot(List<BotConfig> activeBotList) {
        // 틱 전체가 같은 기준 시각을 사용하도록 Clock을 한 번만 읽는다.
            Instant now = clock.instant();

        // FT 뒤 마지막 평점의 지연 노출을 보장한 경기만 메모리에서 비운다.
            clearExpiredClosingFixtures(now);

        // 주문 접수 시점에 적용될 수수료율도 틱당 한 번만 읽어 모든 봇이 공유한다.
            int feeRateBp = Math.toIntExact(marketConfigService.getLong("fee_rate_bp"));
            if (activeBotList == null || activeBotList.isEmpty()) {
                // 활성 봇이 없는 공백을 한 틱으로 이어 붙이지 않도록 이전 가격 이력을 비운다.
                captureReferencePriceHistory(Map.of(), 1);
                return new TickSnapshot(
                        now, Map.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), Map.copyOf(ratingMap),
                        feeRateBp);
            }

        // 지갑과 담당 종목 재고를 한 번씩 읽는다.
            List<Long> botIdList = activeBotList.stream().map(BotConfig::getBotId).distinct().toList();
            List<Wallet> walletList = walletRepository.findAllById(botIdList);
            // 일괄 조회가 빈 목록이면 봇 한 명짜리 틱에 한해 findById로 한 번 더 읽는다.
            if (walletList.isEmpty() && botIdList.size() == 1) {
                walletList = walletRepository.findById(botIdList.getFirst()).stream().toList();
            }
            Map<Long, AssetSnapshot> walletMap = walletList.stream()
                    .collect(Collectors.toMap(
                            Wallet::getMemberId,
                            wallet -> new AssetSnapshot(
                                    Math.addExact(wallet.getBalance(), wallet.getLockedBalance()), 0L)
                    ));

            List<Long> playerIdList = activeBotList.stream()
                    .map(bot -> bot.getPlayer().getId())
                    .distinct()
                    .toList();
            Map<BotPlayerKey, Long> quantityMap = holdingRepository
                    .findByMemberIdInAndPlayerIdIn(botIdList, playerIdList)
                    .stream()
                    .collect(Collectors.toMap(
                            holding -> new BotPlayerKey(holding.getMemberId(), holding.getPlayerId()),
                            holding -> Math.addExact(holding.getQuantity(), holding.getLockedQuantity())
                    ));

        // Repository 변경 없이 전체 체결에서 선수별 최신 행만 남긴다.
            Set<Long> playerIdSet = new HashSet<>(playerIdList);
            Map<Long, Long> referencePriceMap = tradeRepository.findAll().stream()
                    .filter(trade -> playerIdSet.contains(trade.getPlayerId()))
                    .collect(Collectors.toMap(
                            Trade::getPlayerId,
                            Function.identity(),
                            (left, right) -> left.getId() > right.getId() ? left : right
                    ))
                    .entrySet().stream()
                    .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().getPrice()));

        // 체결이 없는 선수도 같은 틱 가격 이력에 들어가도록 상장가로 기준가를 채운다.
            Map<Long, Long> listingPriceMap = activeBotList.stream().collect(Collectors.toMap(
                    bot -> bot.getPlayer().getId(),
                    bot -> bot.getPlayer().getListingPrice(),
                    (first, second) -> first));
            playerIdList.forEach(playerId ->
                    referencePriceMap.putIfAbsent(playerId, listingPriceMap.get(playerId)));

        // 가장 긴 lookback이 현재가까지 비교할 수 있도록 필요한 틱 수만 보관한다.
            int retainedPriceCount = activeBotList.stream()
                    .mapToInt(this::readLookbackTicks)
                    .max()
                    .orElse(0) + 1;
            Map<Long, List<Long>> priceHistoryMap = captureReferencePriceHistory(
                    referencePriceMap, retainedPriceCount);

        // 실적봇별 α와 뉴스 계수 묶음으로 E[s]를 한 틱에 한 번 fold한다.
            Map<PlayerAlphaKey, ExpectationInput> expectationInputMap = expectationInputMap(activeBotList);
            Map<PlayerAlphaKey, Long> esRelativeMilliMap = expectationInputMap.isEmpty()
                    ? Map.of()
                    : loadEsRelativeMilliMap(expectationInputMap, playerIdList, now);

        // supersede된 원본을 제외하고, 전략이 LAZY 연관관계를 만지지 않도록 값으로 평탄화한다.
            List<PlayerMatchEvent> eventList = eventRepository.findAll();
            Set<Long> supersededEventIdSet = eventList.stream()
                    .map(PlayerMatchEvent::getSupersedesEvent)
                    .filter(Objects::nonNull)
                    .map(PlayerMatchEvent::getId)
                    .collect(Collectors.toSet());
            List<EventSnapshot> activeEventList = eventList.stream()
                    .filter(event -> !supersededEventIdSet.contains(event.getId()))
                    .map(this::toEventSnapshot)
                    .sorted(Comparator.comparing(EventSnapshot::receivedAt).thenComparing(EventSnapshot::eventId))
                    .toList();

        // 취소 직후와 같은 가용 자산이 되도록 잠금분을 합친 봇별 자산 스냅샷을 완성한다.
            Map<Long, AssetSnapshot> assetMap = new HashMap<>();
            activeBotList.forEach(bot -> {
                AssetSnapshot wallet = walletMap.get(bot.getBotId());
                // 일괄 조회에서 빠진 지갑은 봇마다 다시 읽고, 끝내 없으면 실패시킨다.
                if (wallet == null) {
                    wallet = walletRepository.findById(bot.getBotId())
                            .map(value -> new AssetSnapshot(
                                    Math.addExact(value.getBalance(), value.getLockedBalance()), 0L))
                            .orElseThrow(() -> new IllegalStateException(
                                    "wallet not found. memberId=" + bot.getBotId()));
                }
                long quantity = quantityMap.getOrDefault(
                        new BotPlayerKey(bot.getBotId(), bot.getPlayer().getId()), 0L);
                assetMap.put(bot.getBotId(), new AssetSnapshot(wallet.balanceUnit(), quantity));
            });

        // 봇별 create가 DB를 다시 읽지 않도록 이번 틱의 공유 입력을 불변 값으로 묶는다.
        return new TickSnapshot(
                now,
                Map.copyOf(assetMap),
                Map.copyOf(referencePriceMap),
                priceHistoryMap,
                Map.copyOf(listingPriceMap),
                activeEventList,
                esRelativeMilliMap,
                Map.copyOf(ratingMap),
                feeRateBp
        );
    }

    /**
     * 공유 스냅샷에서 봇 하나가 이번 틱에 처음 볼 데이터만 조립한다.
     * <p>
     * 평점과 이벤트마다 {@code receivedAt + latency + deterministic jitter <= snapshot.now}
     * 조건을 적용한다. 이미 본 입력은 다시 넣지 않으며, 같은 봇·같은 입력에는 같은 지터가
     * 계산돼 재실행 결과가 달라지지 않는다.
     * <p>
     * <b>흐름</b> — 파라미터·자산 확인 → 아직 안 본 평점 중 노출 가능한 가장 이른 한 장 선택 → 경기·팀 문맥 갱신
     * → 워터마크(경기 첫 평점이면 기준선만) → 관련 경기·뉴스 이벤트 중 이번 틱에 처음 보이는 것만 수집 → {@link BotContext} 조립.
     * 한 번에 평점은 최대 한 장만 넘기므로 밀린 평점은 다음 틱부터 차례로 보인다.
     *
     * @param botConfig 담당 선수와 전략 파라미터가 포함된 봇 설정
     * @param snapshot 이번 틱에서 모든 봇이 공유하는 입력
     * @return 전략이 바로 평가할 수 있도록 평탄화한 봇 컨텍스트
     */
    public BotContext create(BotConfig botConfig, TickSnapshot snapshot) {
        // 담당 종목과 전략 파라미터에서 이 봇의 식별자·반응 지연을 확정한다.
        long botId = botConfig.getBotId();
        long playerId = botConfig.getPlayer().getId();
        Long externalPlayerId = botConfig.getPlayer().getExternalPlayerId();
        JsonNode params = objectMapper.readTree(botConfig.getParams());
        // 이 봇의 반응 지연(초). 평점·이벤트는 수신 시각 + 지연 + 지터가 지나야 보인다(D31).
        long latencySec = params.required("latencySec").asLong();

        // 공유 스냅샷에 이 봇의 취소 후 가용 자산이 반드시 포함되어야 한다.
        AssetSnapshot asset = snapshot.assetMap().get(botId);
        if (asset == null) {
            throw new IllegalStateException("bot asset snapshot not found. botId=" + botId);
        }

        // 아직 보지 않은 평점 스냅샷 중 지연·지터를 통과한 가장 이른 한 장을 고른다.
        Set<RatingKey> seenRatingKeySet = seenRatingKeySetMap.computeIfAbsent(
                botId, ignored -> ConcurrentHashMap.newKeySet());

            /*
                현재 선수의 평점 중 아직 이 봇이 처리하지 않은 스냅샷만 후보로 삼는다.
                각 후보에 봇별 지연 시간과 결정적 지터를 적용해
                현재 시각에 노출 가능한지 확인한 뒤 수신 시각이 가장 이른 한 장을 고른다.
             */
            Map.Entry<RatingKey, RatingSnapshot> visibleRatingEntry = snapshot.ratingMap().entrySet().stream()
                    // snapshot에서 다른 선수들 정보는 제외하고 봇이 담당하는 선수의 정보만 남김
                    .filter(entry -> Objects.equals(entry.getKey().externalPlayerId(), externalPlayerId))
                    // 이미 이 봇에게 노출한 스냅샷은 제외한다.
                    .filter(entry -> !seenRatingKeySet.contains(entry.getKey()))
                    .filter(entry -> isVisible(
                            entry.getValue().receivedAt(),
                            latencySec,
                            Objects.hash(botId, entry.getKey().ratingSnapshotId()),
                            snapshot.now()))
                    .min(Comparator.comparing(
                            (Map.Entry<RatingKey, RatingSnapshot> entry) -> entry.getValue().receivedAt())
                            .thenComparing(entry -> entry.getKey().ratingSnapshotId()))
                    .orElse(null);

        RatingSnapshot currentRating = visibleRatingEntry == null ? null : visibleRatingEntry.getValue();
        // 이번에 새로 볼 평점이 없으면 직전에 본 평점의 경기·팀을 이어서 쓴다.
        FixtureTeamContext fixtureTeamContext = visibleRatingEntry == null
                ? fixtureTeamContextMap.get(botId)
                : new FixtureTeamContext(
                        visibleRatingEntry.getKey().fixtureId(), currentRating.externalTeamId());
        if (visibleRatingEntry != null) {
            fixtureTeamContextMap.put(botId, fixtureTeamContext);
        }
        Long currentFixtureId = fixtureTeamContext == null ? null : fixtureTeamContext.fixtureId();

        /*
            평점 워터마크는 실제 노출 때만 전진한다. 서버 기동 뒤 각 경기의 첫 스냅샷은
            기준선만 세워 주문을 내지 않는다. 이후 스냅샷은 Context에는 갱신 전 값을 담고,
            다음 Context를 위해 지금 값을 기록한다.
         */
        WatermarkKey watermarkKey =
                currentFixtureId == null
                    ? null
                    : new WatermarkKey(botId, currentFixtureId);

        int buyWatermarkMilli =
                watermarkKey == null
                    ? INITIAL_BUY_WATERMARK_MILLI
                    : buyWatermarkMilliMap.getOrDefault(watermarkKey, INITIAL_BUY_WATERMARK_MILLI);

        int sellWatermarkMilli =
                watermarkKey == null
                    ? INITIAL_SELL_WATERMARK_MILLI
                    : sellWatermarkMilliMap.getOrDefault(watermarkKey, INITIAL_SELL_WATERMARK_MILLI);

        Integer ratingMilli =
                currentRating == null
                        ? null
                        : currentRating.ratingMilli();

        if (visibleRatingEntry != null) {
            seenRatingKeySet.add(visibleRatingEntry.getKey());
            if (ratingMilli != null && watermarkKey != null) {
                boolean isBaseline = baselineRatingFixtureIdSetMap
                        .computeIfAbsent(botId, ignored -> ConcurrentHashMap.newKeySet())
                        .add(currentFixtureId);
                if (isBaseline) {
                    buyWatermarkMilli = ratingMilli;
                    sellWatermarkMilli = ratingMilli;
                }
                buyWatermarkMilliMap.put(watermarkKey, Math.max(buyWatermarkMilli, ratingMilli));
                sellWatermarkMilliMap.put(watermarkKey, Math.min(sellWatermarkMilli, ratingMilli));
            }
        }

        // 평점 공급 전에도 본인 이벤트가 있으면 그 경기 전체를 같은 컨텍스트에 포함한다.
        Set<Long> fixtureIdSet = new HashSet<>();
        if (currentFixtureId != null) {
            fixtureIdSet.add(currentFixtureId);
        }
        snapshot.activeEventList().stream()
                .filter(event -> Objects.equals(event.playerId(), playerId)
                        || Objects.equals(event.externalPlayerId(), externalPlayerId))
                .map(EventSnapshot::fixtureId)
                .filter(Objects::nonNull)
                .forEach(fixtureIdSet::add);

        // 봇 기동 또는 재활성화 이전 사건을 다시 반응하지 않도록 노출 하한을 정한다.
        Instant statusChangedAt = botConfig.getStatusChangedAt();
        Instant lowerBound = statusChangedAt != null && statusChangedAt.isAfter(startedAt)
                ? statusChangedAt : startedAt;
        Set<Long> seenEventIdSet = seenEventIdSetMap.computeIfAbsent(
                botId, ignored -> ConcurrentHashMap.newKeySet());
        Map<EventIncidentKey, Set<String>> seenEventIncidentProviderSet =
                seenEventIncidentProviderSetMap.computeIfAbsent(
                        botId, ignored -> new ConcurrentHashMap<>());

        // 관련 사건마다 반응 지연과 결정론적 지터를 적용해 이번 틱의 최초 노출만 모은다.
        List<BotVisibleEvent> visibleEventList = new ArrayList<>();
        for (EventSnapshot event : snapshot.activeEventList()) {
            boolean relevantNews = event.fixtureId() == null
                    && (Objects.equals(event.playerId(), playerId)
                    || Objects.equals(event.externalPlayerId(), externalPlayerId));
            boolean relevantFixtureEvent = event.fixtureId() != null && fixtureIdSet.contains(event.fixtureId());
            if (!relevantNews && !relevantFixtureEvent) {
                continue;
            }
            if (event.receivedAt().isBefore(lowerBound) || seenEventIdSet.contains(event.eventId())) {
                continue;
            }

            EventIncidentKey incidentKey = event.fixtureId() == null ? null : new EventIncidentKey(
                    event.fixtureId(), event.minute(), event.eventType(), event.externalPlayerId(),
                    event.supersededEventType(), event.supersededExternalPlayerId());
            Set<String> seenProviderSet = incidentKey == null
                    ? null
                    : seenEventIncidentProviderSet.get(incidentKey);
            // 이미 본 경기 사건이 다른 provider(또는 provider 없음)로 다시 오면 반응하지 않고 본 것으로만 표시한다.
            if (seenProviderSet != null
                    && (event.provider() == null || !seenProviderSet.contains(event.provider()))) {
                if (event.provider() != null) {
                    seenProviderSet.add(event.provider());
                }
                seenEventIdSet.add(event.eventId());
                continue;
            }

            // 봇·이벤트마다 고정된 0~59초 지터 — 같은 입력이면 다시 실행해도 같은 값이다.
            int jitterSec = Math.floorMod(Objects.hash(botId, event.eventId()), JITTER_RANGE_SECONDS);
            Instant visibleAt = event.receivedAt().plusSeconds(latencySec).plusSeconds(jitterSec);
            if (visibleAt.isAfter(snapshot.now())) {
                continue;
            }

            seenEventIdSet.add(event.eventId());
            if (incidentKey != null) {
                Set<String> providerSet = seenEventIncidentProviderSet.computeIfAbsent(
                        incidentKey, ignored -> ConcurrentHashMap.newKeySet());
                if (event.provider() != null) {
                    providerSet.add(event.provider());
                }
            }
            visibleEventList.add(new BotVisibleEvent(
                    event.eventId(), event.eventType(), event.externalPlayerId(), event.externalTeamId(),
                    event.supersededEventType(), event.supersededExternalPlayerId()
            ));
        }

        // 최근 체결가가 없으면 상장가를 기준가로 사용해 전략 입력을 완성한다.
        long referencePricePt = snapshot.referencePriceMap().getOrDefault(
                playerId, snapshot.listingPriceMap().get(playerId));
        return new BotContext(
                botId,
                playerId,
                referencePricePt,
                snapshot.referencePriceHistoryMap().getOrDefault(
                        playerId, List.of(referencePricePt)),
                snapshot.listingPriceMap().get(playerId),
                esRelativeMilli(botConfig, params, snapshot),
                asset.balanceUnit(),
                asset.quantity(),
                snapshot.feeRateBp(),
                params,
                externalPlayerId,
                fixtureTeamContext == null ? null : fixtureTeamContext.externalTeamId(),
                ratingMilli,
                buyWatermarkMilli,
                sellWatermarkMilli,
                List.copyOf(visibleEventList)
        );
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
     * FT 뒤 마지막 평점 스냅샷을 5분 동안 유지한 뒤 정리 대상으로 표시한다.
     * <p>
     * FT 트랜잭션이 끝나자마자 지우면 반응 지연과 지터가 있는 봇은 마지막 평점을 한 번도
     * 보지 못할 수 있다. 실제 제거는 이후 {@link #loadTickSnapshot(List)}가 시작될 때
     * 보존 시각이 지난 경기를 확인하면서 수행한다.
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
     * 마지막 평점을 노출할 필요가 없는 {@code VOID} 경기와, FT 보존 시간이 끝난 경기에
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
        buyWatermarkMilliMap.keySet().removeIf(key -> key.fixtureId() == fixtureId);
        sellWatermarkMilliMap.keySet().removeIf(key -> key.fixtureId() == fixtureId);
        closingFixtureCleanupAtMap.remove(fixtureId);
    }

    /**
     * VALUE 봇만 선수·α 조합으로 묶는다. 같은 조합은 같은 뉴스 계수여야 하며, 다르면 예외로 멈춘다.
     * <p>
     * <b>호출하는 곳</b> — {@link #loadTickSnapshot}.
     */
    private Map<PlayerAlphaKey, ExpectationInput> expectationInputMap(List<BotConfig> activeBotList) {
        Map<PlayerAlphaKey, ExpectationInput> expectationInputMap = new HashMap<>();
        for (BotConfig botConfig : activeBotList) {
            if (!"VALUE".equals(botConfig.getStrategy())) {
                continue;
            }

            JsonNode params = objectMapper.readTree(botConfig.getParams());
            int alphaBp = readAlphaBp(params);
            NewsFactorMilli newsFactorMilli = readNewsFactorMilli(params);
            PlayerAlphaKey key = new PlayerAlphaKey(botConfig.getPlayer().getId(), alphaBp);
            ExpectationInput input = new ExpectationInput(
                    botConfig.getPlayer().getEs0BaselineMilli(), newsFactorMilli);
            ExpectationInput previousInput = expectationInputMap.putIfAbsent(key, input);
            if (previousInput != null && !previousInput.newsFactorMilli().equals(newsFactorMilli)) {
                throw new IllegalStateException("VALUE bots sharing playerId and alpha must share news factors. "
                        + "playerId=" + key.playerId() + ", alphaBp=" + alphaBp);
            }
        }
        return Map.copyOf(expectationInputMap);
    }

    /**
     * 정산 경기와 활성 뉴스 이력을 시간·종류·ID 순으로 접어 선수·α별 E[s]를 만든다.
     * <p>
     * DB 조회 두 번은 먼저 순차로 끝내고, 조합별 fold만 병렬로 계산한다.
     * <b>호출하는 곳</b> — {@link #loadTickSnapshot}(VALUE 봇이 있을 때만).
     */
    private Map<PlayerAlphaKey, Long> loadEsRelativeMilliMap(
            Map<PlayerAlphaKey, ExpectationInput> expectationInputMap,
            List<Long> playerIdList,
            Instant now
    ) {
        // DB 조회는 먼저 끝내고, 이후 선수·α별 독립 fold만 병렬로 계산한다.
        Map<Long, List<DividendPayoutRepository.SettledExpectationHistory>> payoutHistoryMap =
                dividendPayoutRepository.findSettledExpectationHistoryByPlayerIdIn(playerIdList, now).stream()
                        .collect(Collectors.groupingBy(
                                DividendPayoutRepository.SettledExpectationHistory::getPlayerId));
        Map<Long, List<PlayerMatchEventRepository.ExpectationNewsHistory>> newsHistoryMap = eventRepository
                .findActiveExpectationNewsHistoryByPlayerIdIn(playerIdList)
                .stream()
                .collect(Collectors.groupingBy(
                        PlayerMatchEventRepository.ExpectationNewsHistory::getPlayerId));

        return expectationInputMap.entrySet().parallelStream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> foldEsRelativeMilli(
                                entry.getValue(),
                                payoutHistoryMap.getOrDefault(entry.getKey().playerId(), List.of()),
                                newsHistoryMap.getOrDefault(entry.getKey().playerId(), List.of()),
                                entry.getKey().alphaBp())
                ));
    }

    /**
     * 뉴스는 그 뒤 첫 정산 경기에서 만료되므로, 마지막 정산 경기 뒤 뉴스만 곱한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>정산 경기마다 관측값 {@code s_obs = S × w ÷ E[S]₀}를 구하고, 뉴스와 함께 시각 → 경기 먼저 → ID 순으로 정렬한다.</li>
     *   <li>뒤에서부터 훑어, 뒤에 정산 경기가 있는 뉴스를 만료로 표시한다.</li>
     *   <li>E[s] = 1.0에서 시작해 경기면 {@code E[s] + (s_obs − E[s]) × α}, 만료되지 않은 뉴스면 {@code E[s] × 뉴스 계수}를 적용하고, 매번 하한 0.2로 자른다.</li>
     * </ol>
     * <b>호출하는 곳</b> — {@link #loadEsRelativeMilliMap}.
     */
    private long foldEsRelativeMilli(
            ExpectationInput input,
            List<DividendPayoutRepository.SettledExpectationHistory> payoutHistoryList,
            List<PlayerMatchEventRepository.ExpectationNewsHistory> newsHistoryList,
            int alphaBp
    ) {
        List<ExpectationHistory> historyList = new ArrayList<>();
        for (DividendPayoutRepository.SettledExpectationHistory payoutHistory : payoutHistoryList) {
            long statScoreMilli = Objects.requireNonNull(
                    payoutHistory.getStatScoreMilli(), "settled payout statScoreMilli is required");
            long difficultyWeightMilli = Objects.requireNonNull(
                    payoutHistory.getDifficultyWeightMilli(), "settled payout difficulty weight is required");
            long observedSMilli = botExpectationCalculator.observedSMilli(
                    statScoreMilli, difficultyWeightMilli, input.es0BaselineMilli());
            historyList.add(ExpectationHistory.match(
                    Objects.requireNonNull(payoutHistory.getKickoffAt(), "settled payout kickoffAt is required"),
                    Objects.requireNonNull(payoutHistory.getPayoutId(), "settled payout id is required"),
                    observedSMilli));
        }
        for (PlayerMatchEventRepository.ExpectationNewsHistory newsHistory : newsHistoryList) {
            historyList.add(ExpectationHistory.news(
                    Objects.requireNonNull(newsHistory.getReceivedAt(), "news receivedAt is required"),
                    Objects.requireNonNull(newsHistory.getEventId(), "news eventId is required"),
                    EventType.valueOf(newsHistory.getEventType())));
        }
        historyList.sort(Comparator.comparing(ExpectationHistory::occurredAt)
                .thenComparing(history -> history.isMatch() ? 0 : 1)
                .thenComparing(ExpectationHistory::id));

        Set<Long> expiredNewsEventIdSet = new HashSet<>();
        boolean hasLaterSettledMatch = false;
        for (int index = historyList.size() - 1; index >= 0; index--) {
            ExpectationHistory history = historyList.get(index);
            if (history.isMatch()) {
                hasLaterSettledMatch = true;
            } else if (hasLaterSettledMatch) {
                expiredNewsEventIdSet.add(history.id());
            }
        }

        long esRelativeMilli = INITIAL_ES_RELATIVE_MILLI;
        for (ExpectationHistory history : historyList) {
            if (history.isMatch()) {
                esRelativeMilli = Math.max(MIN_ES_RELATIVE_MILLI,
                        botExpectationCalculator.updateEsMilli(
                                esRelativeMilli, history.observedSMilli(), alphaBp));
            } else if (!expiredNewsEventIdSet.contains(history.id())) {
                esRelativeMilli = Math.max(MIN_ES_RELATIVE_MILLI,
                        botExpectationCalculator.applyNewsFactorMilli(
                                esRelativeMilli, input.newsFactorMilli().forEvent(history.eventType())));
            }
        }
        return esRelativeMilli;
    }

    /** VALUE 봇이면 공유 스냅샷에서 이 봇의 선수·α 조합 E[s]를 꺼내고, 다른 전략이면 {@code null}이다. 조합이 없으면 예외로 멈춘다. */
    private Long esRelativeMilli(BotConfig botConfig, JsonNode params, TickSnapshot snapshot) {
        if (!"VALUE".equals(botConfig.getStrategy())) {
            return null;
        }

        PlayerAlphaKey key = new PlayerAlphaKey(botConfig.getPlayer().getId(), readAlphaBp(params));
        Long esRelativeMilli = snapshot.esRelativeMilliMap().get(key);
        if (esRelativeMilli == null) {
            throw new IllegalStateException("E[s] snapshot not found. playerId=" + key.playerId()
                    + ", alphaBp=" + key.alphaBp());
        }
        return esRelativeMilli;
    }

    /** params의 {@code alpha}를 bp로 읽는다. (0, 1] 밖이면 거절한다. */
    private int readAlphaBp(JsonNode params) {
        int alphaBp = BotStrategy.rateBp(params, "alpha");
        if (alphaBp <= 0 || alphaBp > BotStrategy.BP_DENOMINATOR) {
            throw new IllegalArgumentException("alpha must be in (0, 1]");
        }
        return alphaBp;
    }

    /** params의 {@code newsFactorMilli}에서 부상·출전 정지·복귀 계수(×1,000)를 읽는다. */
    private NewsFactorMilli readNewsFactorMilli(JsonNode params) {
        JsonNode factorNode = params.required("newsFactorMilli");
        return new NewsFactorMilli(
                factorNode.required(EventType.INJURY.name()).asLong(),
                factorNode.required(EventType.SUSPENSION.name()).asLong(),
                factorNode.required(EventType.RETURN.name()).asLong());
    }

    /** 수신 시각 + 반응 지연 + 해시로 정한 0~59초 지터가 틱 시각 이하이면 노출한다. 호출: {@link #create}(평점 선택). */
    private boolean isVisible(Instant receivedAt, long latencySec, int hash, Instant now) {
        int jitterSec = Math.floorMod(hash, JITTER_RANGE_SECONDS);
        return !receivedAt.plusSeconds(latencySec).plusSeconds(jitterSec).isAfter(now);
    }

    /** 보존 시각이 지난 종료 경기의 메모리 상태를 {@link #clearFixture}로 비운다. 호출: {@link #loadTickSnapshot}(틱 시작). */
    private void clearExpiredClosingFixtures(Instant now) {
        closingFixtureCleanupAtMap.entrySet().stream()
                .filter(entry -> !entry.getValue().isAfter(now))
                .map(Map.Entry::getKey)
                .toList()
                .forEach(this::clearFixture);
    }

    /**
     * 선수별 기준가를 현재 틱에 한 번 추가하고 필요한 lookback 길이만 남긴다.
     * <p>
     * 이번 틱에 없는 선수의 이력은 지운다. 이력 Map이 일반 {@code HashMap}이라 {@code synchronized}로 한 번에 한 스레드만 고친다.
     * <b>호출하는 곳</b> — {@link #loadTickSnapshot}.
     */
    private synchronized Map<Long, List<Long>> captureReferencePriceHistory(
            Map<Long, Long> referencePriceMap,
            int retainedPriceCount
    ) {
        referencePriceHistoryMap.keySet().retainAll(referencePriceMap.keySet());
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

    /** 봇 params의 {@code lookbackTicks}(MOMENTUM)를 읽는다. 없는 전략은 0이다. 호출: {@link #loadTickSnapshot}(보관할 가격 이력 길이 계산). */
    private int readLookbackTicks(BotConfig botConfig) {
        JsonNode params = objectMapper.readTree(botConfig.getParams());
        if (!params.has(LOOKBACK_TICKS_PARAM)) {
            return 0;
        }

        int lookbackTicks = params.required(LOOKBACK_TICKS_PARAM).asInt();
        if (lookbackTicks <= 0) {
            throw new IllegalArgumentException("lookbackTicks must be positive");
        }
        return lookbackTicks;
    }

    /** 이벤트 엔티티를 틱 동안 공유할 값으로 평탄화한다. 정정 이벤트면 대체한 원본의 종류·선수 번호도 함께 담는다. */
    private EventSnapshot toEventSnapshot(PlayerMatchEvent event) {
        PlayerMatchEvent superseded = event.getSupersedesEvent();
        return new EventSnapshot(
                event.getId(),
                event.getFixture() == null ? null : event.getFixture().getId(),
                event.getPlayer() == null ? null : event.getPlayer().getId(),
                event.getEventType(),
                event.getExternalPlayerId(),
                event.getExternalTeamId(),
                superseded == null ? null : superseded.getEventType(),
                superseded == null ? null : superseded.getExternalPlayerId(),
                event.getMinute(),
                event.getProvider(),
                event.getReceivedAt()
        );
    }


    /** 선수·α 조합의 E[s] 계산 입력 — 상장 시점 E[S]₀(×1,000)와 뉴스 계수. */
    private record ExpectationInput(long es0BaselineMilli, NewsFactorMilli newsFactorMilli) {
    }

    /** VALUE 봇의 뉴스 계수(×1,000). 900이면 E[s]에 0.9를 곱한다. 0 이하는 거절한다. */
    private record NewsFactorMilli(long injury, long suspension, long returned) {
        private NewsFactorMilli {
            if (injury <= 0 || suspension <= 0 || returned <= 0) {
                throw new IllegalArgumentException("news factors must be positive");
            }
        }

        private long forEvent(EventType eventType) {
            return switch (eventType) {
                case INJURY -> injury;
                case SUSPENSION -> suspension;
                case RETURN -> returned;
                default -> throw new IllegalArgumentException("unsupported E[s] news type: " + eventType);
            };
        }
    }

    /** E[s] fold에 넣을 사건 하나 — 정산 경기(관측값)나 뉴스(종류). */
    private record ExpectationHistory(
            Instant occurredAt,
            boolean isMatch,
            long id,
            Long observedSMilli,
            EventType eventType
    ) {
        private static ExpectationHistory match(Instant occurredAt, long id, long observedSMilli) {
            return new ExpectationHistory(occurredAt, true, id, observedSMilli, null);
        }

        private static ExpectationHistory news(Instant occurredAt, long id, EventType eventType) {
            return new ExpectationHistory(occurredAt, false, id, null, eventType);
        }
    }

    /** 봇·담당 선수 재고 조회 키. */
    private record BotPlayerKey(long botId, long playerId) {
    }

    /** 워터마크는 경기 단위 상태다 — 새 경기 = 새 키 = 자동 초기화 (BOT-DESIGN §2.3). */
    private record WatermarkKey(long botId, long fixtureId) {
    }

    /** 봇이 마지막으로 본 평점의 경기와 그때 담당 선수의 팀 번호. {@code PanicStrategy}의 상대 팀 골 판정에 쓰인다. */
    private record FixtureTeamContext(long fixtureId, Long externalTeamId) {
    }

    /** provider가 달라도 같은 경기 사건인지 가르는 키 — 경기·분·종류·선수와 정정 대상. */
    private record EventIncidentKey(
            long fixtureId,
            Integer minute,
            EventType eventType,
            Long externalPlayerId,
            EventType supersededEventType,
            Long supersededExternalPlayerId
    ) {
    }
}
