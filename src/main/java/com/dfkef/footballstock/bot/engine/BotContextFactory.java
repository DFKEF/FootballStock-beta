package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import com.dfkef.footballstock.bot.domain.BotObservationType;

import com.dfkef.footballstock.bot.domain.PanicBotState;
import com.dfkef.footballstock.bot.domain.BotInputObservation;
import com.dfkef.footballstock.bot.domain.BotOrderSignal;
import com.dfkef.footballstock.bot.repository.BotInputObservationRepository;
import com.dfkef.footballstock.bot.repository.BotOrderSignalRepository;
import com.dfkef.footballstock.bot.repository.MomentumBotStateRepository;
import com.dfkef.footballstock.bot.repository.PanicBotStateRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.PriceCandleRepository;
import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.EventSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.PlayerAlphaKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.BotPlayerKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.ExpectationInput;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.NewsFactorMilli;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.SettledExpectationInput;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.NewsExpectationInput;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.EventIncidentKey;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.FixtureTeamContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.RatingObservation;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.PanicInputSnapshot;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.dto.BotDecisionData;
import com.dfkef.footballstock.bot.dto.MomentumData;
import com.dfkef.footballstock.bot.dto.PanicData;
import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.domain.Order;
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
import java.time.Instant;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 봇 엔진 한 틱의 공통 데이터를 한 번 읽고, 봇별 반응 지연을 적용해 {@link BotContext}를 만든다.
 * <p>
 * {@link #loadTickSnapshot(List, Instant)}는 지갑·재고·가격·이벤트·평점을 공통 스냅샷으로 묶는다.
 * {@link #create(BotConfig, TickSnapshot)}는 기존 메모리 관측 경로이며,
 * {@link #createForOrderDecision}은 모멘텀·패닉의 DB 판단·관측·주문 근거를 복구한다.
 * <p>
 * 평점 수신·메모리 관측·종료 입력 정리는 {@link BotInputLifecycle}이 소유한다.
 * 이 클래스는 공유 입력 조회와 봇별 입력 선택·Context 조립을 담당하며,
 * 경기·뉴스 이력의 기대치 계산은 {@link BotExpectationCalculator}에 맡긴다.
 */
@Component
@RequiredArgsConstructor
public class BotContextFactory {

    private static final int JITTER_RANGE_SECONDS = 60;  // 봇·입력마다 0~59초의 결정론적 지터
    private static final String LOOKBACK_TICKS_PARAM = "lookbackTicks";
    private static final int INITIAL_BUY_RATING_UPPER_BOUND_MILLI = 7_500;  // 경기 첫 평점을 보기 전 매수 평점 상한(워터마크) 기본값(평점 7.5)
    private static final int INITIAL_SELL_RATING_LOWER_BOUND_MILLI = 6_000;  // 경기 첫 평점을 보기 전 매도 평점 하한(워터마크) 기본값(평점 6.0)

    private final PlayerMatchEventRepository eventRepository;
    private final DividendPayoutRepository dividendPayoutRepository;
    private final TradeRepository tradeRepository;
    private final HoldingRepository holdingRepository;
    private final WalletRepository walletRepository;
    private final MarketConfigService marketConfigService;
    private final BotExpectationCalculator botExpectationCalculator;
    private final ObjectMapper objectMapper;    // 전략 JSON 파라미터 파서
    private final BotInputLifecycle botInputLifecycle;
    private final BotOrderSignalRepository signalRepository;
    private final MomentumBotStateRepository momentumStateRepository;
    private final PanicBotStateRepository panicStateRepository;
    private final BotInputObservationRepository observationRepository;
    private final OrderRepository orderRepository;
    private final PriceCandleRepository candleRepository;

    /**
     * 한 틱에서 모든 봇이 공유할 지갑·재고·현재 기준가·틱 가격 이력·활성 이벤트와 E[s]를 읽는다.
     * E[s]는 정산 경기·활성 뉴스 이력을 T0에 고정한 시각 기준으로 한 번만 fold한다.
     * <p>
     * 이 메서드가 만든 스냅샷의 {@code now}를 모든 봇이 공유하므로, 같은 틱 안에서
     * 시각이 흐르더라도 반응 지연 판정 결과가 달라지지 않는다.
     * <p>
     * <b>흐름</b> — 수수료율 → 지갑·재고 → 선수별 최근 체결가(없으면 상장가) → 기준가 이력 누적
     * → VALUE 봇 E[s] fold → 활성 이벤트 평탄화 → 봇별 자산 스냅샷.
     *
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(틱마다 전체 활성 봇), {@code BotOrderService.submitBotSignal}(단일 봇 접수 직전 재검증).
     *
     * @param activeBotList 이번 틱에 평가할 활성 봇 목록
     * @param now 호출자가 Clock에서 고정한 틱 시각. 전체 틱과 단일 봇 접수 재검증 모두 이 값을 사용
     * @return 봇별 {@link #create(BotConfig, TickSnapshot)}가 DB 재조회 없이 사용할 공통 입력
     */
    @Transactional(readOnly = true)
    public TickSnapshot loadTickSnapshot(List<BotConfig> activeBotList, Instant now) {
        /*
            1단계: 주문 접수 시점에 적용될 수수료율도 틱당 한 번만 읽어 모든 봇이 공유한다.
                  활성 봇이 없으면 가격 이력을 비우고 평점만 담은 스냅샷을 돌려준다
         */
        int feeRateBp = Math.toIntExact(marketConfigService.getLong("fee_rate_bp"));
        if (activeBotList == null || activeBotList.isEmpty()) {
            // 활성 봇이 없는 공백을 한 틱으로 이어 붙이지 않도록 이전 가격 이력을 비운다.
            botInputLifecycle.captureReferencePriceHistory(Map.of(), 1);
            return new TickSnapshot(
                    now, Map.of(), Map.of(), Map.of(), Map.of(), List.of(), Map.of(), botInputLifecycle.snapshotRatings(),
                    feeRateBp);
        }

        /*
            2단계: 지갑과 담당 종목 재고를 한 번씩 읽는다.
                  둘 다 총액(가용 + 예약)과 예약분을 따로 담아, 뒤에서 봇별 자산 스냅샷으로 합친다
         */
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
                                Math.addExact(wallet.getBalance(), wallet.getLockedBalance()), 0L,
                                wallet.getLockedBalance(), 0L)
                ));

        List<Long> playerIdList = activeBotList.stream()
                .map(bot -> bot.getPlayer().getId())
                .distinct()
                .toList();
        Map<BotPlayerKey, AssetSnapshot> quantityMap = holdingRepository
                .findByMemberIdInAndPlayerIdIn(botIdList, playerIdList)
                .stream()
                .collect(Collectors.toMap(
                        holding -> new BotPlayerKey(holding.getMemberId(), holding.getPlayerId()),
                        holding -> new AssetSnapshot(0L,
                                Math.addExact(holding.getQuantity(), holding.getLockedQuantity()),
                                0L, holding.getLockedQuantity())
                ));

        /*
            3단계: 선수별 현재 기준가를 정한다.
                  Repository 변경 없이 전체 체결에서 선수별 최신 행만 남긴다.
                  체결이 없는 선수는 상장가로 채운다
         */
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

        /*
            4단계: 기준가 이력을 한 틱 늘린다.
                  가장 긴 lookback이 현재가까지 비교할 수 있도록 필요한 틱 수만 보관한다
         */
        int retainedPriceCount = activeBotList.stream()
                .mapToInt(this::readLookbackTicks)
                .max()
                .orElse(0) + 1;
        Map<Long, List<Long>> priceHistoryMap = botInputLifecycle.captureReferencePriceHistory(
                referencePriceMap, retainedPriceCount);

        /*
            5단계: 실적봇별 α와 뉴스 계수 묶음으로 E[s]를 한 틱에 한 번 fold한다.
                  VALUE 봇이 없으면 계산하지 않는다
         */
        Map<PlayerAlphaKey, ExpectationInput> expectationInputMap = expectationInputMap(activeBotList);
        Map<PlayerAlphaKey, Long> esRelativeMilliMap = expectationInputMap.isEmpty()
                ? Map.of()
                : loadEsRelativeMilliMap(expectationInputMap, playerIdList, now);

        /*
            6단계: 활성 사건 목록을 만든다.
                  supersede된 원본을 제외하고, 전략이 LAZY 연관관계를 만지지 않도록 값으로 평탄화한다
         */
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

        /*
            7단계: 봇별 자산 스냅샷을 만든다.
                  총 자산과 예약분을 함께 보관해 신규 주문의 가용분과 은퇴 판정의 총보유량을 구분한다
         */
        Map<Long, AssetSnapshot> assetMap = new HashMap<>();
        activeBotList.forEach(bot -> {
            AssetSnapshot wallet = walletMap.get(bot.getBotId());
            // 일괄 조회에서 빠진 지갑은 봇마다 다시 읽고, 끝내 없으면 실패시킨다.
            if (wallet == null) {
                wallet = walletRepository.findById(bot.getBotId())
                        .map(value -> new AssetSnapshot(
                                Math.addExact(value.getBalance(), value.getLockedBalance()), 0L,
                                value.getLockedBalance(), 0L))
                        .orElseThrow(() -> new IllegalStateException(
                                "wallet not found. memberId=" + bot.getBotId()));
            }
            AssetSnapshot quantity = quantityMap.getOrDefault(
                    new BotPlayerKey(bot.getBotId(), bot.getPlayer().getId()), new AssetSnapshot(0L, 0L));
            assetMap.put(bot.getBotId(), new AssetSnapshot(wallet.balanceUnit(), quantity.quantity(),
                    wallet.lockedBalanceUnit(), quantity.lockedQuantity()));
        });

        /*
            8단계: 봇별 create가 DB를 다시 읽지 않도록 이번 틱의 공유 입력을 불변 값으로 묶는다.
                  평점은 입력 생애주기의 메모리에서 이번 틱 복사본을 받는다
         */
        return new TickSnapshot(
                now,
                Map.copyOf(assetMap),
                Map.copyOf(referencePriceMap),
                priceHistoryMap,
                Map.copyOf(listingPriceMap),
                activeEventList,
                esRelativeMilliMap,
                botInputLifecycle.snapshotRatings(),
                feeRateBp
        );
    }

    /**
     * 모멘텀·패닉의 주문 판단용 컨텍스트를 메모리 대신 DB의 관측·상태·근거로 조립한다.
     * <p>
     * <b>왜 있나</b> — 모멘텀·패닉은 판단을 DB에 저장하고 접수를 따로 한다(BOT-DESIGN §7.4). 그래서 "이미 본 입력"과
     * "살아 있는 근거"도 DB에서 읽어야 재기동·롤백 뒤에도 같은 판단이 이어진다. 이 메서드는 입력을 읽기만 하고 소비하지 않는다 —
     * 관측 기록은 판단이 커밋될 때 {@code OrderService}가 남긴다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>모멘텀·패닉이 아니면 {@link #create(BotConfig, TickSnapshot)}로 넘긴다.</li>
     *   <li>자산을 확인하고, 저장 근거를 연결 주문 상태와 함께 복구한다({@link #loadSignals}).</li>
     *   <li>모멘텀은 {@link #momentumInput}, 패닉은 {@link #panicInput}으로 전략 입력을 만든다.</li>
     *   <li>예약분을 뺀 가용 자산으로 {@link BotContext}를 조립한다.</li>
     * </ol>
     * <b>호출하는 곳</b> — {@code BotOrderService.evaluateBotDecision}, {@code BotOrderService.submitBotSignal}(접수 직전 재검증).
     *
     * @param botConfig 담당 선수와 전략 파라미터가 포함된 봇 설정
     * @param snapshot 이번 틱에서 모든 봇이 공유하는 입력
     * @param allowNewOrders 신규 참여 허용 여부. 비참여 틱에도 기존 근거 검증 자료는 공급한다
     * @return 전략이 바로 평가할 수 있도록 평탄화한 봇 컨텍스트
     */
    public BotContext createForOrderDecision(BotConfig botConfig, TickSnapshot snapshot, boolean allowNewOrders) {
        BotStrategyType strategy = botConfig.getStrategy();

        /*
            1단계: 모멘텀·패닉이 아니면 기존 메모리 관측 경로(create)로 넘긴다.
                  MM·Value는 저장 근거를 쓰지 않으므로 아래 단계를 타지 않는다
         */
        if (strategy != BotStrategyType.MOMENTUM && strategy != BotStrategyType.PANIC) {
            return create(botConfig, snapshot);
        }

        /*
            2단계: 담당 종목·파라미터와 기존 주문 근거를 확인한다.
                  자산은 틱 스냅샷에서 꺼내고(없으면 실패), 저장 근거는 연결 주문의 실제 상태·잔량과 함께 복구한다.
                  연결 주문을 못 찾으면 loadSignals가 실패한다 — 미접수로 착각해 다시 주문하지 않게 하려는 것이다
         */

            long botId = botConfig.getBotId();
            long playerId = botConfig.getPlayer().getId();
            Long externalPlayerId = botConfig.getPlayer().getExternalPlayerId();

            JsonNode params = objectMapper.readTree(botConfig.getParams());
            AssetSnapshot asset = Objects.requireNonNull(snapshot.assetMap().get(botId), "bot asset missing");

            List<BotDecisionData.SignalSnapshot> signals = loadSignals(botId, playerId);

        /*
            3단계: 전략별 입력을 조립한다. 비참여 틱에도 기존 근거 검증은 계속한다.
                  모멘텀은 momentumInput 한 번으로 끝난다(봉·체결·저장 상태·근거 범위 재구성 봉).
                  패닉은 panicInput에서 저장 상태와 이번에 볼 입력을 조회한다
         */

            MomentumData.Input momentumInput = strategy == BotStrategyType.MOMENTUM
                    ? momentumInput(botId, playerId, params, snapshot.now(), signals, allowNewOrders)
                    : null;

            PanicInputSnapshot panicSnapshot = strategy == BotStrategyType.PANIC
                    ? panicInput(botConfig, params, snapshot, signals, allowNewOrders)
                    : null;

        /*
            4단계: 신규 주문에 재사용할 수 있는 가용 자산만 Context에 넣는다.
                  가용 = 총액 − 예약분. 기존 주문에 묶인 자산을 새 주문 예산으로 다시 쓰지 않는다.
                  기준가는 틱 스냅샷의 최근 체결가, 없으면 상장가다. E[s]는 두 전략이 쓰지 않아 null이다
         */
        long reference = snapshot.referencePriceMap().getOrDefault(playerId, botConfig.getPlayer().getListingPrice());
        return new BotContext(
                botId,
                playerId,
                reference,
                snapshot.referencePriceHistoryMap().getOrDefault(playerId, List.of(reference)),
                botConfig.getPlayer().getListingPrice(),
                null,
                asset.availableBalanceUnit(),
                asset.availableQuantity(),
                snapshot.feeRateBp(),
                params,
                externalPlayerId,
                panicSnapshot == null ? null : panicSnapshot.externalTeamId(),
                panicSnapshot == null ? null : panicSnapshot.ratingMilli(),
                panicSnapshot == null ? INITIAL_BUY_RATING_UPPER_BOUND_MILLI : panicSnapshot.buyRatingUpperBoundMilli(),
                panicSnapshot == null ? INITIAL_SELL_RATING_LOWER_BOUND_MILLI : panicSnapshot.sellRatingLowerBoundMilli(),
                panicSnapshot == null ? List.of() : panicSnapshot.visibleEvents(),
                momentumInput,
                panicSnapshot == null ? null : panicSnapshot.input());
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
     * <p>
     * 기존 메모리 관측으로 컨텍스트를 조립한다. MM·Value와 기존 메모리 관측 호출에서 사용한다.
     * 노출한 입력은 이 자리에서 {@link BotInputLifecycle}에 "본 것"으로 기록하므로, 이후 판단이 실패해도 다시 보여주지 않는다.
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(일반 경로), {@link #createForOrderDecision}(모멘텀·패닉이 아닐 때).
     *
     * @param botConfig 담당 선수와 전략 파라미터가 포함된 봇 설정
     * @param snapshot 이번 틱에서 모든 봇이 공유하는 입력
     * @return 전략이 바로 평가할 수 있도록 평탄화한 봇 컨텍스트
     */
    public BotContext create(BotConfig botConfig, TickSnapshot snapshot) {
        /*
            1단계: 담당 종목과 전략 파라미터에서 이 봇의 식별자·반응 지연을 확정한다
         */
        long botId = botConfig.getBotId();
        long playerId = botConfig.getPlayer().getId();
        Long externalPlayerId = botConfig.getPlayer().getExternalPlayerId();
        JsonNode params = objectMapper.readTree(botConfig.getParams());
        // 이 봇의 반응 지연(초). 평점·이벤트는 수신 시각 + 지연 + 지터가 지나야 보인다(D31).
        long latencySec = params.required("latencySec").asLong();

        /*
            2단계: 공유 스냅샷에 이 봇의 취소 후 가용 자산이 반드시 포함되어야 한다
         */
        AssetSnapshot asset = snapshot.assetMap().get(botId);
        if (asset == null) {
            throw new IllegalStateException("bot asset snapshot not found. botId=" + botId);
        }

        /*
            3단계: 아직 보지 않은 평점 스냅샷 중 지연·지터를 통과한 가장 이른 한 장을 고른다.
                  메모리 관측·팀 문맥·워터마크의 갱신은 입력 생애주기에서 담당한다.
                  고른 평점은 이 자리에서 본 것으로 기록되고, 워터마크는 갱신 전 값을 받는다
         */
        Set<RatingKey> seenRatingKeySet = botInputLifecycle.seenRatings(botId);
        Map.Entry<RatingKey, RatingSnapshot> visibleRatingEntry = earliestVisibleRating(
                snapshot, botId, externalPlayerId, latencySec, seenRatingKeySet::contains);

        RatingObservation observation = botInputLifecycle.observeRating(
                botId,
                visibleRatingEntry == null ? null : visibleRatingEntry.getKey(),
                visibleRatingEntry == null ? null : visibleRatingEntry.getValue());
        FixtureTeamContext fixtureTeamContext = observation.fixtureTeamContext();
        Long currentFixtureId = fixtureTeamContext == null ? null : fixtureTeamContext.fixtureId();
        Integer ratingMilli = observation.ratingMilli();
        int buyRatingUpperBoundMilli = observation.buyRatingUpperBoundMilli();
        int sellRatingLowerBoundMilli = observation.sellRatingLowerBoundMilli();

        /*
            4단계: 사건을 읽을 경기를 정한다.
                  평점 공급 전에도 본인 이벤트가 있으면 그 경기 전체를 같은 컨텍스트에 포함한다
         */
        Set<Long> fixtureIdSet = new HashSet<>();
        if (currentFixtureId != null) {
            fixtureIdSet.add(currentFixtureId);
        }
        addPlayerFixtures(snapshot.activeEventList(), playerId, externalPlayerId, fixtureIdSet);

        /*
            5단계: 봇 기동 또는 재활성화 이전 사건을 다시 반응하지 않도록 노출 하한을 정한다.
                  서버 기동 시각과 봇 상태 변경 시각 중 늦은 쪽이다
         */
        Instant statusChangedAt = botConfig.getStatusChangedAt();
        Instant startedAt = botInputLifecycle.startedAt();
        Instant lowerBound = statusChangedAt != null && statusChangedAt.isAfter(startedAt)
                ? statusChangedAt : startedAt;
        /*
            6단계: 관련 사건마다 반응 지연과 결정론적 지터를 적용해 이번 틱의 최초 노출만 모은다.
                  관련 없는 사건 → 하한 이전·이미 본 사건 → 다른 공급자의 같은 사건(본 것으로만 표시) → 아직 안 보이는 사건 순서로 거른다.
                  남은 사건은 본 것으로 기록하고 전략 입력에 넣는다
         */
        List<BotVisibleEvent> visibleEventList = new ArrayList<>();
        for (EventSnapshot event : snapshot.activeEventList()) {
            boolean relevantNews = event.fixtureId() == null
                    && belongsToPlayer(event, playerId, externalPlayerId);
            boolean relevantFixtureEvent = event.fixtureId() != null && fixtureIdSet.contains(event.fixtureId());
            if (!relevantNews && !relevantFixtureEvent) {
                continue;
            }
            if (event.receivedAt().isBefore(lowerBound) || botInputLifecycle.hasSeenEvent(botId, event.eventId())) {
                continue;
            }

            // 이미 본 경기 사건이 다른 provider(또는 provider 없음)로 다시 오면 반응하지 않고 본 것으로만 표시한다.
            if (botInputLifecycle.isDuplicateIncident(botId, event)) {
                botInputLifecycle.recordEvent(botId, event);
                continue;
            }

            // 봇·이벤트마다 고정된 0~59초 지터 — 같은 입력이면 다시 실행해도 같은 값이다.
            int jitterSec = Math.floorMod(Objects.hash(botId, event.eventId()), JITTER_RANGE_SECONDS);
            Instant visibleAt = event.receivedAt().plusSeconds(latencySec).plusSeconds(jitterSec);
            if (visibleAt.isAfter(snapshot.now())) {
                continue;
            }

            botInputLifecycle.recordEvent(botId, event);
            visibleEventList.add(toVisibleEvent(event));
        }

        /*
            7단계: 최근 체결가가 없으면 상장가를 기준가로 사용해 전략 입력을 완성한다.
                  VALUE 봇이면 공유 스냅샷의 E[s]도 함께 넣는다
         */
        long referencePricePt = snapshot.referencePriceMap().getOrDefault(
                playerId, snapshot.listingPriceMap().get(playerId));
        // 모멘텀·패닉은 기존 주문의 예약분을 재사용하지 않는다. MM·Value의 기존 계산은 유지한다.
        boolean retainsSignalOrders = botConfig.getStrategy() == BotStrategyType.MOMENTUM
                || botConfig.getStrategy() == BotStrategyType.PANIC;
        return new BotContext(
                botId,
                playerId,
                referencePricePt,
                snapshot.referencePriceHistoryMap().getOrDefault(
                        playerId, List.of(referencePricePt)),
                snapshot.listingPriceMap().get(playerId),
                esRelativeMilli(botConfig, params, snapshot),
                retainsSignalOrders ? asset.availableBalanceUnit() : asset.balanceUnit(),
                retainsSignalOrders ? asset.availableQuantity() : asset.quantity(),
                snapshot.feeRateBp(),
                params,
                externalPlayerId,
                fixtureTeamContext == null ? null : fixtureTeamContext.externalTeamId(),
                ratingMilli,
                buyRatingUpperBoundMilli,
                sellRatingLowerBoundMilli,
                List.copyOf(visibleEventList),
                null,
                null);
    }

    /*
        PRIVATE
     */

    /**
     * 패닉의 저장 관측·경기별 상태·정정 근거와 이번에 노출할 입력을 조회한다.
     * Context를 만들 때만 호출하며 입력 소비나 DB 상태 변경은 하지 않는다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>이 봇이 DB에 커밋한 관측에서 이미 본 평점·사건 키를 읽는다.</li>
     *   <li>아직 안 본 평점 중 노출 가능한 가장 이른 한 장을 고르고, 경기별 저장 상태를 읽는다.</li>
     *   <li>사건 원본과, 이 봇에게 이미 보이는 정정이 대체한 원본 ID를 읽는다.</li>
     *   <li>판단할 경기를 하나로 정한다(새 평점의 경기 → 미관측 사건의 경기 → 마지막 상태의 경기).</li>
     *   <li>그 경기의 저장 상태로 평점·팀·워터마크를 채우고 평점 관측을 준비한다.</li>
     *   <li>정정 계보, 사건을 읽을 경기 범위, 이미 본 사건의 공급자 목록을 만든다.</li>
     *   <li>사건을 받은 순서대로 돌며 검증용({@code activeEvents})과 판단용({@code observations}·{@code visibleEvents})으로 나눈다.</li>
     *   <li>패닉 입력과 Context에 넣을 값을 묶어 돌려준다.</li>
     * </ol>
     * <b>호출하는 곳</b> — {@link #createForOrderDecision}(패닉 봇일 때).
     *
     * @param params 봇 파라미터. {@code latencySec}·{@code signalManagementStartedAt}을 읽는다
     * @param signals {@link #loadSignals}로 복구한 이 봇의 근거
     * @param allowNewOrders 신규 참여 허용 여부. 그대로 {@code PanicData.Input}에 담는다
     * @return 패닉 입력과 Context의 평점·팀·워터마크·판단용 사건
     */
    private PanicInputSnapshot panicInput(
            BotConfig botConfig, JsonNode params, TickSnapshot snapshot,
            List<BotDecisionData.SignalSnapshot> signals, boolean allowNewOrders
    ) {
        long botId = botConfig.getBotId();
        long playerId = botConfig.getPlayer().getId();
        Long externalPlayerId = botConfig.getPlayer().getExternalPlayerId();
        Integer ratingMilli = null;
        Long externalTeamId = null;
        int buyRatingUpperBoundMilli = INITIAL_BUY_RATING_UPPER_BOUND_MILLI;
        int sellRatingLowerBoundMilli = INITIAL_SELL_RATING_LOWER_BOUND_MILLI;
        List<BotVisibleEvent> visibleEvents = new ArrayList<>();


        /*
            1단계: 이 봇이 이미 본 평점·사건 키를 DB 관측에서 읽는다.
                  커밋된 DB 관측만 입력을 소비한다. Context 생성 실패·롤백은 입력을 숨기지 않는다
         */
            List<BotInputObservation> observed = observationRepository.findByBotId(botId);
            Set<String> seenRatings = observedInputKeys(observed, BotObservationType.RATING);
            Set<String> seenEvents = observedInputKeys(observed, BotObservationType.EVENT);
            long latencySec = params.required("latencySec").asLong();

        /*
            2단계: 이번에 볼 평점 한 장을 고르고, 이 봇의 경기별 저장 상태를 읽는다.
                  밀린 평점은 한 틱에 한 장씩만 넘겨 다음 틱부터 차례로 보이게 한다
         */

            // 담당 선수 평점 중 아직 관측하지 않았고 반응 지연이 지난 것 가운데 가장 먼저 받은 한 장.
            Map.Entry<RatingKey, RatingSnapshot> rating = earliestVisibleRating(
                    snapshot, botId, externalPlayerId, latencySec,
                    key -> seenRatings.contains(key.observationKey()));
            List<PanicBotState> states = panicStateRepository.findByBotIdOrderByUpdatedAtAsc(botId);

        /*
            3단계: 사건 원본과 정정 관계를 읽는다.
                  정정은 이 봇에게 보이기 시작한 것만 반영한다 — 아직 못 본 정정으로 옛 사건을 먼저 지우지 않는다
         */

            // 사건은 DB 전체를 읽는다. DB에 사건이 하나도 없으면 틱 스냅샷의 사건 목록을 쓴다.
            List<PlayerMatchEvent> source = eventRepository.findAll();
            List<EventSnapshot> allEvents = source.isEmpty()
                    ? snapshot.activeEventList()
                    : source.stream()
                    .map(this::toEventSnapshot)
                    .toList();

            // 이 봇에게 이미 보이는 정정 행이 대체한 원본 사건 ID. 대체된 사건은 판단·검증 대상에서 뺀다.
            Set<Long> replacedIds = source.stream()
                    .filter(event -> event.getSupersedesEvent() != null)
                    .filter(event -> isVisible(
                            event.getReceivedAt(), latencySec,
                            Objects.hash(botId, event.getId()), snapshot.now()))
                    .map(event -> event.getSupersedesEvent().getId())
                    .collect(Collectors.toSet());

        /*
            4단계: 이번 판단의 경기를 하나로 정한다.
                  새 평점이 있으면 그 경기 → 없으면 아직 관측하지 않은 관련 사건 중 가장 먼저 받은 사건의 경기
                  → 그것도 없으면 마지막으로 상태를 남긴 경기. 한 판단은 한 경기의 팀 문맥으로만 한다
         */

            // 새 사건으로 노출할 하한 시각 — 근거 관리 전환 시각, 없으면 봇 상태가 바뀐 시각. 이보다 오래된 사건에는 새로 반응하지 않는다.
            Instant lowerBound = params.has("signalManagementStartedAt")
                    ? Instant.parse(params.required("signalManagementStartedAt").asString())
                    : botConfig.getStatusChangedAt();
            Set<Long> knownFixtures = states.stream()
                    .map(PanicBotState::getFixtureId)
                    .collect(Collectors.toSet());

            // 아직 관측하지 않은 관련 경기 사건 중 가장 먼저 받은 사건의 경기. 평점이 없을 때 이번에 판단할 경기다.
            Long pendingFixture = allEvents.stream()
                    .filter(event -> event.fixtureId() != null)
                    .filter(event -> !replacedIds.contains(event.eventId()))
                    .filter(event -> knownFixtures.contains(event.fixtureId())
                            || belongsToPlayer(event, playerId, externalPlayerId))
                    .filter(event -> !seenEvents.contains(Long.toString(event.eventId())))
                    .filter(event -> lowerBound == null || !event.receivedAt().isBefore(lowerBound))
                    .filter(event -> isVisible(
                            event.receivedAt(), latencySec,
                            Objects.hash(botId, event.eventId()), snapshot.now()))
                    .min(Comparator.comparing(EventSnapshot::receivedAt)
                            .thenComparingLong(EventSnapshot::eventId))
                    .map(EventSnapshot::fixtureId)
                    .orElse(null);

            // 이번 판단의 경기: 새 평점의 경기 → 미관측 사건의 경기 → 마지막으로 상태를 남긴 경기.
            Long fixtureId;
            if (rating != null) {
                fixtureId = rating.getKey().fixtureId();
            } else if (pendingFixture != null) {
                fixtureId = pendingFixture;
            } else {
                fixtureId = states.isEmpty() ? null : states.getLast().getFixtureId();
            }

        /*
            5단계: 판단 경기의 저장 상태로 평점·팀·워터마크를 채우고, 고른 평점의 관측을 남긴다.
                  상태가 없는 경기면 초기 워터마크 그대로다. 관측은 판단이 커밋될 때 함께 저장된다
         */

            PanicData.State state = states.stream()
                    .filter(row -> Objects.equals(row.getFixtureId(), fixtureId))
                    .findFirst()
                    .map(PanicBotState::snapshot)
                    .orElse(null);
            ratingMilli = rating == null ? null : rating.getValue().ratingMilli();

            // 그 경기에서 뛴 팀 — 평점에 팀이 있으면 그것을, 없으면 저장 상태의 팀을 쓴다.
            externalTeamId = state == null ? null : state.externalTeamId();
            if (rating != null && rating.getValue().externalTeamId() != null) {
                externalTeamId = rating.getValue().externalTeamId();
            }
            if (state != null) {
                buyRatingUpperBoundMilli = state.buyRatingUpperBoundMilli();
                sellRatingLowerBoundMilli = state.sellRatingLowerBoundMilli();
            }

            List<BotDecisionData.Observation> observations = new ArrayList<>();
            if (rating != null) {
                observations.add(new BotDecisionData.Observation(BotObservationType.RATING, rating.getKey().observationKey(),
                        fixtureId, rating.getValue().receivedAt()));
            }

        /*
            6단계: 사건을 고를 준비를 한다.
                  정정 계보(정정 행 → 원본), 사건을 읽을 경기 범위, 이미 본 사건의 공급자 목록을 만든다
         */

        // 사건 정정도 봇별 노출 시각을 따른다. 아직 보지 않은 정정으로 옛 근거를 먼저 지우지 않는다.
        Map<Long, Long> supersedesById = source.stream()
                .filter(event -> event.getSupersedesEvent() != null)
                .collect(Collectors.toMap(
                        PlayerMatchEvent::getId,
                        event -> event.getSupersedesEvent().getId()));

            // 사건을 읽을 경기 — 이번 판단 경기, 저장 근거의 경기, 담당 선수 사건이 나온 경기.
            Set<Long> relevantFixtures = new HashSet<>();
            if (fixtureId != null) {
                relevantFixtures.add(fixtureId);
            }
            signals.stream()
                    .map(value -> value.signal().panicBasis())
                    .filter(Objects::nonNull)
                    .map(PanicData.Basis::fixtureId)
                    .filter(Objects::nonNull)
                    .forEach(relevantFixtures::add);
            addPlayerFixtures(allEvents, playerId, externalPlayerId, relevantFixtures);

            // 같은 사건(경기·분·종류·선수)을 이미 어느 공급자에게서 봤는지. 다른 공급자가 보낸 같은 사건을 중복 반응하지 않게 한다.
            Map<EventIncidentKey, Set<String>> seenIncidents = new HashMap<>();
            allEvents.stream()
                    .filter(event -> seenEvents.contains(Long.toString(event.eventId())))
                    .filter(event -> event.fixtureId() != null && event.provider() != null)
                    .forEach(event -> seenIncidents.computeIfAbsent(EventIncidentKey.from(event), ignored -> new HashSet<>())
                            .add(event.provider()));

        /*
            7단계: 사건을 받은 순서대로 한 번 돌며 두 갈래로 나눈다.
                  activeEvents — 지금 살아 있는 사건 전부(이미 본 것 포함). 저장 근거가 정정됐는지 검증하는 자료다.
                  observations·visibleEvents — 판단 경기에서 처음 보는 사건만. 관측으로 남기고,
                                               다른 공급자가 보낸 같은 사건이 아니면 전략의 판단 입력에 넣는다
         */

            List<PanicData.EventBasis> activeEvents = new ArrayList<>();
            List<EventSnapshot> orderedEvents = allEvents.stream()
                    .sorted(Comparator.comparing(EventSnapshot::receivedAt)
                            .thenComparingLong(EventSnapshot::eventId))
                    .toList();

            for (EventSnapshot event : orderedEvents) {
                // 경기 없는 뉴스는 담당 선수 것만, 경기 사건은 관련 경기 것만 본다.
                boolean relevant = event.fixtureId() == null
                        ? belongsToPlayer(event, playerId, externalPlayerId)
                        : relevantFixtures.contains(event.fixtureId());
                if (!relevant || replacedIds.contains(event.eventId())
                        || !isVisible(
                        event.receivedAt(), latencySec,
                        Objects.hash(botId, event.eventId()), snapshot.now())) {
                    continue;
                }

                activeEvents.add(eventBasis(event, supersedesById.get(event.eventId())));

                // 중간 정정 행을 근거로 가진 주문도 같은 말단 정정으로 검증한다.
                Long ancestor = supersedesById.get(event.eventId());
                Set<Long> lineage = new HashSet<>();
                while (ancestor != null) {
                    if (!lineage.add(ancestor)) {
                        throw new IllegalStateException("cyclic event correction lineage");
                    }
                    ancestor = supersedesById.get(ancestor);
                    if (ancestor != null) {
                        activeEvents.add(eventBasis(event, ancestor));
                    }
                }

                // 여기부터는 판단용이다. 이미 봤거나 하한 시각 이전 사건은 검증 목록에만 남긴다.
                String key = Long.toString(event.eventId());
                if (seenEvents.contains(key) || lowerBound != null && event.receivedAt().isBefore(lowerBound)) {
                    continue;
                }

                // 새 사건은 한 경기의 역사 팀 문맥으로만 판단한다. 다른 경기 입력은 소비하지 않고 다음 평가로 남긴다.
                if (event.fixtureId() != null && !Objects.equals(event.fixtureId(), fixtureId)) {
                    continue;
                }
                observations.add(new BotDecisionData.Observation(BotObservationType.EVENT, key, event.fixtureId(), event.receivedAt()));

                // 관측은 남기되, 다른 공급자에게서 이미 본 같은 사건이면 판단 입력에는 넣지 않는다.
                if (event.fixtureId() != null) {
                    Set<String> providers = seenIncidents.get(EventIncidentKey.from(event));
                    boolean duplicate = isDuplicateIncident(event, providers);
                    if (event.provider() != null) {
                        seenIncidents.computeIfAbsent(EventIncidentKey.from(event), ignored -> new HashSet<>())
                                .add(event.provider());
                    }
                    if (duplicate) {
                        continue;
                    }
                }
                visibleEvents.add(toVisibleEvent(event));
            }

        /*
            8단계: 패닉 입력을 조립한다. 평점 스냅샷 ID가 있어야 전략이 "새 평점"으로 판단한다
         */

            PanicData.Input panicInput = new PanicData.Input(snapshot.now(), fixtureId,
                    rating == null ? null : rating.getKey().ratingSnapshotId(), state, signals,
                    List.copyOf(activeEvents), List.copyOf(observations), allowNewOrders);

            return new PanicInputSnapshot(panicInput, ratingMilli, externalTeamId,
                    buyRatingUpperBoundMilli, sellRatingLowerBoundMilli, List.copyOf(visibleEvents));
    }

    /**
     * 이 봇·종목의 주문 근거({@code bot_order_signal})를 전략이 읽을 {@code SignalSnapshot} 목록으로 복구한다.
     * <p>
     * <b>왜 있나</b> — 전략은 "지금 살아 있는 근거가 무엇이고, 그 주문이 아직 호가창에 남았는가"를 알아야
     * 근거를 유지하거나 무효화하고, 같은 근거로 두 번 주문하지 않는다. 그런데 이 정보는 세 곳에 나뉘어 있다 —
     * 판단 당시의 원래 근거는 JSON에, 이후 바뀐 처리 상태는 근거 행에, 실제 체결 결과는 주문에. 이 셋을 한 값으로 합친다.
     * <p>
     * DB의 처리 상태가 정본이고 JSON은 원본 근거와 고정 계산값이다. 조회 실패는 그대로 전파한다.
     * <ul>
     *   <li>원래 근거({@code signalDataJson} JSON) — 고정 의도(가격·수량), 모멘텀 굴곡 근거, 패닉 평점·사건 근거.
     *       판단 때 한 번 쓰고 고치지 않으므로, JSON 안의 상태는 만들 때 값(PENDING·SKIPPED) 그대로다.</li>
     *   <li>근거 행 — 근거 키·예산·지금 처리 상태·종료 사유. 상태는 접수·무효화로 바뀌므로 이 값으로 덮어쓴다.</li>
     *   <li>연결 주문 — 실제 주문 상태와 미체결 잔량. 체결 수량을 추정하지 않고 주문에서 그대로 읽는다. 미접수면 상태 {@code null}, 잔량 0.</li>
     * </ul>
     * 연결 주문 ID가 있는데 주문이 없으면 예외로 판단을 멈춘다 — 조회 실패를 "미접수"로 착각해 다시 주문하지 않게 한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #createForOrderDecision}(모멘텀·패닉 공통 2단계).
     * <b>쓰는 곳</b> — {@link #momentumInput}(살아 있는 근거의 원래 범위 재구성), {@link #panicInput}(근거가 속한 경기),
     * {@code MomentumStrategy}·{@code PanicStrategy}(근거 유지·무효화, 같은 키 중복 방지, 방향별 한도 — {@code SignalSnapshot.active()}로 활성 여부 판단).
     *
     * @param botId 봇 회원 ID
     * @param playerId 담당 종목 ID
     * @return 근거를 만든 순서(ID 오름차순)의 스냅샷. 끝난 근거(SKIPPED·REJECTED·INVALIDATED)도 넣는다 —
     *         전략이 같은 근거 키를 다시 쓰지 않으려면 이미 쓴 키를 모두 알아야 한다
     */
    private List<BotDecisionData.SignalSnapshot> loadSignals(long botId, long playerId) {
        List<BotOrderSignal> rows = signalRepository.findByBotIdAndPlayerIdOrderByIdAsc(botId, playerId);

        // 원본 근거를 복구한 뒤 DB의 현재 처리 상태와 연결 주문을 붙인다.
        return rows.stream()
                .map(row -> {
                    // 원래 근거·고정 의도는 JSON에서, 지금 상태·사유·예산은 행에서 가져온다(JSON 속 상태는 만들 때 값이다).
                    BotDecisionData.Signal original = objectMapper.readValue(
                            row.getSignalDataJson(), BotDecisionData.Signal.class);
                    BotDecisionData.Signal signal = new BotDecisionData.Signal(
                            row.getSignalKey(), original.intent(), row.getBudgetUnit(),
                            original.momentumBasis(), original.panicBasis(), row.getStatus(), row.getEndReason(),
                            original.priceSelection());

                    // 연결 주문의 실제 상태·잔량. 미접수면 없음, 연결이 있는데 주문이 없으면 실패한다.
                    Order order = row.getOrderId() == null
                            ? null
                            : orderRepository.findById(row.getOrderId())
                            .orElseThrow(() -> new IllegalStateException("linked order missing"));

                    return new BotDecisionData.SignalSnapshot(
                            row.getId(), signal, row.getOrderId(),
                            order == null ? null : order.getStatus(),
                            order == null ? 0L : order.getRemainingQuantity());
                })
                .toList();
    }

    /**
     * 설정된 UTC 범위의 실제 닫힌 봉과 지난 검사 이후 모든 체결을 공급한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>{@code horizon}으로 봉 간격을 정한다(SHORT 1분봉, MEDIUM 15분봉, LONG 1시간봉).</li>
     *   <li>관찰 끝을 봉 간격 경계로 내림해 진행 중인 봉을 빼고, 관찰 길이(15분·24시간·7일)만큼 앞을 시작으로 둔다.</li>
     *   <li>저장 상태를 복구하고, 이번 관찰 범위의 실제 닫힌 봉을 읽는다.</li>
     *   <li>마지막 검사 이후 체결과 최근 체결을 읽는다.</li>
     *   <li>재검증할 원래 근거 범위를 모은다(저장 상태의 근거 + 살아 있는 주문 근거).</li>
     *   <li>그 범위마다 체결로 봉 종가를 다시 만든다(보관 정책으로 봉이 지워졌어도 재검증할 수 있게).</li>
     * </ol>
     * <b>호출하는 곳</b> — {@link #createForOrderDecision}(모멘텀 봇일 때).
     *
     * @param params 봇 파라미터. {@code horizon}을 읽는다
     * @param now 틱 시각
     * @param signals {@link #loadSignals}로 복구한 이 봇의 근거
     * @param allowNewOrders 신규 참여 허용 여부. 그대로 {@code MomentumData.Input}에 담는다
     * @return 모멘텀 전략 입력
     */
    private MomentumData.Input momentumInput(long botId, long playerId, JsonNode params, Instant now,
                                             List<BotDecisionData.SignalSnapshot> signals, boolean allowNewOrders) {
        /*
            1단계: horizon으로 봉 간격을 정한다
         */
        String horizon = params.required("horizon").asText();
        CandleInterval interval = switch (horizon) {
            case "SHORT" -> CandleInterval.MIN_1;
            case "MEDIUM" -> CandleInterval.MIN_15;
            case "LONG" -> CandleInterval.HOUR_1;
            default -> throw new IllegalArgumentException("unknown momentum horizon: " + horizon);
        };
        long seconds = interval.length().toSeconds();

        /*
            2단계: 관찰 범위를 정한다.
                  관찰 끝 = 지금을 봉 간격으로 내린 경계. 그 뒤에 시작한 진행 봉은 쓰지 않는다.
         */
        Instant end = candleBoundary(now, seconds);
        Instant start = end.minus(switch (horizon) {
            case "SHORT" -> Duration.ofMinutes(15);
            case "MEDIUM" -> Duration.ofHours(24);
            default -> Duration.ofDays(7);
        });

        /*
            3단계: 저장된 판단을 복구하고 이번 관찰 범위의 실제 닫힌 봉을 읽는다.
         */
        MomentumData.State state = momentumStateRepository.findById(botId)
                .map(row -> {
                    MomentumData.Basis basis = row.getBasis() == null
                            ? null
                            : objectMapper.readValue(row.getBasis(), MomentumData.Basis.class);
                    return row.snapshot(basis);
                })
                .orElse(null);
        List<MomentumData.Candle> candles = candleRepository
                .findByPlayerIdAndIntervalAndBucketStartBetweenOrderByBucketStart(
                        playerId, interval, start, end)
                .stream()
                .filter(row -> row.getBucketStart().isBefore(end))
                .map(row -> new MomentumData.Candle(row.getBucketStart(), row.getClosePrice()))
                .toList();

        /*
            4단계: 경계 이탈을 검사할 체결과 최근 체결을 읽는다.
                  경계 검사를 이어 갈 위치. 처음이면 0이라 그 종목의 모든 체결을 읽는다.
         */
        long cursor = state == null || state.lastCheckedTradeId() == null ? 0L : state.lastCheckedTradeId();
        List<MomentumData.TradePrice> trades = tradeRepository
                .findByPlayerIdAndIdGreaterThanOrderByExecutedAtAscIdAsc(playerId, cursor)
                .stream()
                .map(trade -> new MomentumData.TradePrice(
                        trade.getId(), trade.getExecutedAt(), trade.getPrice()))
                .toList();
        MomentumData.TradePrice latest = tradeRepository.findTopByPlayerIdOrderByIdDesc(playerId)
                .map(trade -> new MomentumData.TradePrice(
                        trade.getId(), trade.getExecutedAt(), trade.getPrice()))
                .orElse(null);

        /*
            5단계: 재검증할 원래 근거 범위를 모은다 — 저장 상태의 근거와 아직 살아 있는 주문 근거
         */
        List<MomentumData.Basis> bases = new ArrayList<>();
        if (state != null && state.basis() != null) {
            bases.add(state.basis());
        }
        signals.stream()
                .filter(BotDecisionData.SignalSnapshot::active)
                .map(value -> value.signal().momentumBasis())
                .filter(Objects::nonNull)
                .forEach(bases::add);

        /*
            6단계: 근거 범위의 체결을 봉 구간별로 묶어 구간의 마지막 체결가를 종가로 삼는다.
                  시각순 TreeMap이라 시간순 봉이 된다.
         */
        Map<Instant, MomentumData.Candle> retained = new TreeMap<>();
        for (MomentumData.Basis basis : bases.stream().distinct().toList()) {
            Map<Instant, Trade> lastByBucket = new TreeMap<>();
            long bucketSeconds = basis.interval().length().toSeconds();
            List<Trade> basisTrades = tradeRepository
                    .findByPlayerIdAndExecutedAtGreaterThanEqualAndExecutedAtLessThanOrderByExecutedAtAscIdAsc(
                            playerId, basis.windowStart(), basis.windowEnd());

            for (Trade trade : basisTrades) {
                Instant bucket = candleBoundary(trade.getExecutedAt(), bucketSeconds);
                lastByBucket.put(bucket, trade);
            }
            lastByBucket.forEach((bucket, trade) ->
                    retained.put(bucket, new MomentumData.Candle(bucket, trade.getPrice())));
        }

        return new MomentumData.Input(now, start, end, interval, candles, trades, latest, state, signals,
                List.copyOf(retained.values()), allowNewOrders);
    }

    /**
     * 커밋된 관측에서 지정한 입력 종류의 식별자를 모은다. 호출: {@link #panicInput}({@code RATING}·{@code EVENT}).
     *
     * @param observed 이 봇의 DB 관측 전체
     * @param inputKind 고를 입력 종류
     * @return 이미 본 입력의 키 — 사건은 사건 ID 문자열, 평점은 {@code 경기ID:외부선수ID:평점스냅샷ID}
     */
    private Set<String> observedInputKeys(List<BotInputObservation> observed, BotObservationType inputKind) {
        return observed.stream()
                .filter(row -> inputKind == row.getInputKind())
                .map(BotInputObservation::getInputKey)
                .collect(Collectors.toSet());
    }

    /**
     * DB·메모리의 관측 판정을 받아 반응 지연이 지난 가장 이른 평점을 고른다.
     * 호출: {@link #create}(메모리 관측으로 판정), {@link #panicInput}(DB 관측으로 판정). 후보가 없으면 {@code null}.
     * <p>
     * 한 틱에 한 장만 고른다. 밀린 평점은 다음 틱부터 받은 순서대로 한 장씩 보인다.
     * 같은 시각에 받은 평점은 스냅샷 ID 순으로 고정해 다시 실행해도 같은 평점을 고른다.
     *
     * @param alreadySeen 이 봇이 이미 본 평점인지 판정하는 함수. 메모리 경로와 DB 경로가 서로 다른 판정을 넘긴다
     * @return 이번에 노출할 평점 키와 값. 없으면 {@code null}
     */
    private Map.Entry<RatingKey, RatingSnapshot> earliestVisibleRating(
            TickSnapshot snapshot, long botId, Long externalPlayerId, long latencySec,
            Predicate<RatingKey> alreadySeen) {
        /*
            현재 선수의 평점 중 아직 이 봇이 처리하지 않은 스냅샷만 후보로 삼는다.
            각 후보에 봇별 지연 시간과 결정적 지터를 적용해
            현재 시각에 노출 가능한지 확인한 뒤 수신 시각이 가장 이른 한 장을 고른다.
         */
        return snapshot.ratingMap().entrySet().stream()
                // snapshot에서 다른 선수들 정보는 제외하고 봇이 담당하는 선수의 정보만 남김
                .filter(entry -> Objects.equals(entry.getKey().externalPlayerId(), externalPlayerId))
                // 이미 이 봇에게 노출한 스냅샷은 제외한다.
                .filter(entry -> !alreadySeen.test(entry.getKey()))
                .filter(entry -> isVisible(
                        entry.getValue().receivedAt(), latencySec,
                        Objects.hash(botId, entry.getKey().ratingSnapshotId()), snapshot.now()))
                .min(Comparator.comparing(
                                (Map.Entry<RatingKey, RatingSnapshot> entry) -> entry.getValue().receivedAt())
                        .thenComparing(entry -> entry.getKey().ratingSnapshotId()))
                .orElse(null);
    }

    /**
     * 내부 선수 ID 또는 외부 선수 ID로 담당 선수의 사건인지 확인한다.
     * 사건 행에 내부 선수 연결이 없고 외부 번호만 있는 경우가 있어 둘 중 하나만 맞아도 담당 선수 사건으로 본다.
     */
    private boolean belongsToPlayer(EventSnapshot event, long playerId, Long externalPlayerId) {
        return Objects.equals(event.playerId(), playerId)
                || Objects.equals(event.externalPlayerId(), externalPlayerId);
    }

    /**
     * 담당 선수의 사건이 속한 경기를 현재 판단의 관련 경기 목록에 합친다.
     * 담당 선수가 나온 경기라면 상대 팀 골처럼 남의 사건도 판단에 필요하므로, 경기 단위로 범위를 넓힌다.
     * 호출: {@link #create}(4단계), {@link #panicInput}(6단계).
     */
    private void addPlayerFixtures(List<EventSnapshot> events, long playerId, Long externalPlayerId,
                                   Set<Long> fixtureIds) {
        events.stream()
                .filter(event -> belongsToPlayer(event, playerId, externalPlayerId))
                .map(EventSnapshot::fixtureId)
                .filter(Objects::nonNull)
                .forEach(fixtureIds::add);
    }

    /**
     * 다른 공급자 또는 공급자 정보 없이 재수신된 동일 사건인지 확인한다.
     * 같은 공급자가 같은 키의 사건을 또 보내면(예: 한 선수의 같은 분 두 골) 별개의 사건으로 본다. 호출: {@link #panicInput}(7단계).
     *
     * @param providers 같은 사건 키로 이미 본 공급자 목록. 처음 보는 사건이면 {@code null}
     */
    private boolean isDuplicateIncident(EventSnapshot event, Set<String> providers) {
        return providers != null
                && (event.provider() == null || !providers.contains(event.provider()));
    }

    /**
     * 같은 사건을 직접 정정과 조상 사건 정정의 검증 자료로 변환한다.
     * <p>
     * 정정이 여러 번 이어지면(A → B → C) 저장된 근거는 중간의 A나 B를 가리킬 수 있다. 그래서 말단 C 하나를
     * "B를 정정함", "A를 정정함" 두 장으로 만들어, 어느 사건을 근거로 가졌든 C와 비교할 수 있게 한다. 호출: {@link #panicInput}(7단계).
     *
     * @param event 지금 살아 있는 사건(정정 말단)
     * @param supersedesEventId 이 자료에서 "정정한 대상"으로 적을 사건 ID. 직접 원본이거나 그 위 조상이다. 정정이 아니면 {@code null}
     */
    private PanicData.EventBasis eventBasis(EventSnapshot event, Long supersedesEventId) {
        return new PanicData.EventBasis(
                event.eventId(), event.fixtureId(), event.eventType(),
                event.externalPlayerId(), event.externalTeamId(), event.supersededEventType(),
                event.supersededExternalPlayerId(), event.minute(), supersedesEventId);
    }

    /** 전략에 전달할 사건의 판정 필드만 꺼낸다. 수신 시각·공급자 같은 노출 판정용 값은 전략에 넘기지 않는다. 호출: {@link #create}, {@link #panicInput}. */
    private BotVisibleEvent toVisibleEvent(EventSnapshot event) {
        return new BotVisibleEvent(
                event.eventId(), event.eventType(), event.externalPlayerId(), event.externalTeamId(),
                event.supersededEventType(), event.supersededExternalPlayerId());
    }

    /** 주어진 시각을 UTC 봉 구간의 시작 경계로 내린다. 예: 1분봉에서 12:03:41 → 12:03:00. 호출: {@link #momentumInput}. */
    private Instant candleBoundary(Instant time, long seconds) {
        return Instant.ofEpochSecond(Math.floorDiv(time.getEpochSecond(), seconds) * seconds);
    }

    /**
     * VALUE 봇만 선수·α 조합으로 묶는다. 같은 조합은 같은 뉴스 계수여야 하며, 다르면 예외로 멈춘다.
     * <p>
     * 같은 선수·α면 같은 이력으로 같은 E[s]가 나오므로 조합마다 한 번만 계산하려는 묶음이다.
     * 뉴스 계수까지 같아야 결과가 같으므로, 계수가 다르면 한 값으로 묶을 수 없어 설정 오류로 본다.
     * <b>호출하는 곳</b> — {@link #loadTickSnapshot}.
     *
     * @return 선수·α 조합별 E[s] 계산 입력(E[S]₀와 뉴스 계수). VALUE 봇이 없으면 빈 Map
     */
    private Map<PlayerAlphaKey, ExpectationInput> expectationInputMap(List<BotConfig> activeBotList) {
        Map<PlayerAlphaKey, ExpectationInput> expectationInputMap = new HashMap<>();
        for (BotConfig botConfig : activeBotList) {
            if (botConfig.getStrategy() != BotStrategyType.VALUE) {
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
     * <ul>
     *   <li>정산 경기 — 틱 시각 이전에 정산이 끝난 경기의 S·w(포함 판정 {@code settledAt <= now}, FORMULAS §6.3).</li>
     *   <li>뉴스 — 경기와 무관한 부상·출전 정지·복귀 뉴스 중 정정되지 않은 것.</li>
     * </ul>
     * <b>호출하는 곳</b> — {@link #loadTickSnapshot}(VALUE 봇이 있을 때만).
     *
     * @param now 틱 시각. 이 시각 이후에 정산된 경기는 넣지 않아 같은 틱 안의 결과가 흔들리지 않는다
     * @return 선수·α 조합별 E[s] × 1,000
     */
    private Map<PlayerAlphaKey, Long> loadEsRelativeMilliMap(
            Map<PlayerAlphaKey, ExpectationInput> expectationInputMap,
            List<Long> playerIdList,
            Instant now
    ) {
        // DB 조회는 먼저 끝내고, 이후 선수·α별 독립 fold만 병렬로 계산한다.
        Set<Long> expectationPlayerIds = expectationInputMap.keySet().stream()
                .map(PlayerAlphaKey::playerId)
                .collect(Collectors.toSet());
        Map<Long, List<SettledExpectationInput>> payoutHistoryMap = dividendPayoutRepository
                .findSettledExpectationHistoryByPlayerIdIn(playerIdList, now).stream()
                .filter(row -> expectationPlayerIds.contains(row.getPlayerId()))
                .collect(Collectors.groupingBy(
                        DividendPayoutRepository.SettledExpectationHistory::getPlayerId,
                        Collectors.mapping(row -> new SettledExpectationInput(
                                Objects.requireNonNull(row.getKickoffAt(), "settled payout kickoffAt is required"),
                                Objects.requireNonNull(row.getPayoutId(), "settled payout id is required"),
                                Objects.requireNonNull(row.getStatScoreMilli(), "settled payout statScoreMilli is required"),
                                Objects.requireNonNull(row.getDifficultyWeightMilli(), "settled payout difficulty weight is required")),
                                Collectors.toList())));
        Map<Long, List<NewsExpectationInput>> newsHistoryMap = eventRepository
                .findActiveExpectationNewsHistoryByPlayerIdIn(playerIdList).stream()
                .filter(row -> expectationPlayerIds.contains(row.getPlayerId()))
                .collect(Collectors.groupingBy(
                        PlayerMatchEventRepository.ExpectationNewsHistory::getPlayerId,
                        Collectors.mapping(row -> new NewsExpectationInput(
                                Objects.requireNonNull(row.getReceivedAt(), "news receivedAt is required"),
                                Objects.requireNonNull(row.getEventId(), "news eventId is required"),
                                EventType.valueOf(row.getEventType())),
                                Collectors.toList())));

        return expectationInputMap.entrySet().parallelStream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> botExpectationCalculator.calculateRelativeExpectationMilli(
                                entry.getValue(),
                                payoutHistoryMap.getOrDefault(entry.getKey().playerId(), List.of()),
                                newsHistoryMap.getOrDefault(entry.getKey().playerId(), List.of()),
                                entry.getKey().alphaBp())
                ));
    }

    /** VALUE 봇이면 공유 스냅샷에서 이 봇의 선수·α 조합 E[s]를 꺼내고, 다른 전략이면 {@code null}이다. 조합이 없으면 예외로 멈춘다. */
    private Long esRelativeMilli(BotConfig botConfig, JsonNode params, TickSnapshot snapshot) {
        if (botConfig.getStrategy() != BotStrategyType.VALUE) {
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

    /** 수신 시각 + 반응 지연 + 해시로 정한 0~59초 지터가 틱 시각 이하이면 노출한다. 호출: {@link #earliestVisibleRating}(평점), {@link #panicInput}(사건·정정). */
    private boolean isVisible(Instant receivedAt, long latencySec, int hash, Instant now) {
        int jitterSec = Math.floorMod(hash, JITTER_RANGE_SECONDS);
        return !receivedAt.plusSeconds(latencySec).plusSeconds(jitterSec).isAfter(now);
    }

    /**
     * 봇 params의 {@code lookbackTicks}(MOMENTUM)를 읽는다. 없는 전략은 0이다. 호출: {@link #loadTickSnapshot}(보관할 가격 이력 길이 계산).
     * 지금 모멘텀 설정은 {@code horizon}을 쓰고 전환 때 {@code lookbackTicks}를 지우므로, 전환 전 설정에만 값이 있다.
     */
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


}
