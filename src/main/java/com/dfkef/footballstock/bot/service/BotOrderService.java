package com.dfkef.footballstock.bot.service;
import com.dfkef.footballstock.bot.domain.BotStrategyType;
import com.dfkef.footballstock.bot.domain.BotDecisionReason;
import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import com.dfkef.footballstock.bot.strategy.BotStrategy;
import com.dfkef.footballstock.market.domain.HoldingId;
import com.dfkef.footballstock.player.domain.BotIntensity;
import java.util.stream.Collectors;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.node.ObjectNode;
import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.repository.ValueTradingCycleOrderRepository;
import com.dfkef.footballstock.bot.repository.BotOrderSignalRepository;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.engine.BotContextFactory;
import com.dfkef.footballstock.bot.engine.BotInputLifecycle;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.dto.BotOrderPriceData.PriceSelection;
import com.dfkef.footballstock.bot.strategy.BotOrderPriceCalculator;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.service.OrderValidator.PriceBand;
import java.util.ArrayList;
import tools.jackson.databind.ObjectMapper;
import com.dfkef.footballstock.bot.domain.BotOrderSignal;
import com.dfkef.footballstock.bot.domain.BotOrderSignalStatus;
import com.dfkef.footballstock.market.dto.OrderExecutionData.OrderValidationResult;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.domain.OrderEventPolicy;
import com.dfkef.footballstock.market.dto.OrderExecutionData.OrderSubmissionStarted;
import com.dfkef.footballstock.market.dto.OrderExecutionData.OrderBookChanged;
import org.springframework.context.event.EventListener;
import org.springframework.transaction.annotation.Propagation;

/**
 * 봇 판단·근거 관리와 주문 실행을 연결한다.
 * <p>
 * <b>왜 있나</b>: {@code OrderService}는 사용자·봇이 함께 쓰는 공통 주문 서비스라 봇 정책을 모른다. 봇에게만 있는 일은 여기에 모은다.
 * <ul>
 *   <li>모멘텀·패닉 판단을 선수 락 아래에서 저장하고, 커밋 뒤 고정 의도를 따로 접수한다.</li>
 *   <li>OFF·은퇴·만료·강도 전환 때 어떤 봇 주문을 지우고 어떤 근거를 끝낼지 고른다.</li>
 *   <li>{@code OrderService}가 보내는 주문 이벤트를 받아 MM 호가를 다시 맞춘다.</li>
 * </ul>
 * <p><b>알림을 끄는 이유</b>: 이 클래스가 {@code OrderService}를 부를 때는 SUPPRESS를 쓴다. MM 갱신을 이 클래스가 앞뒤로 직접 하기 때문이다.
 * <p>
 * 선수 락 아래 판단·취소·저장을 한 트랜잭션으로 묶고, 커밋 후 고정 의도를 별도로 접수한다.
 * 실제 주문 검증·예약·매칭·취소는 {@link OrderService}를 사용한다.
 * 일반 주문의 동기 이벤트도 같은 선수 락·트랜잭션에서 받아 MM 호가에 반영한다.
 * 같은 락 안에서 {@link MarketMakerStrategy}로 수량 기반 MM 호가를 맞춘다(주문은 명령 전·후, 취소는 후).
 * 새 MM 상태가 없는 종목에서는 정합화가 아무것도 하지 않는다.
 * <p><b>호출하는 곳</b>
 * <ul>
 *   <li>{@code BotEngine}: 판단 저장과 별도 고정 의도 접수</li>
 *   <li>{@code BotOrderCleanupScheduler}: 미관리 만료·OFF·은퇴 정리</li>
 *   <li>{@code ListingService.changeBotIntensity}: 강도 전환 정리</li>
 *   <li>{@code OrderService}의 주문 이벤트: 아래 두 리스너</li>
 * </ul>
 * <p><b>락 순서</b>: 선수 행 → 주문 행 → 지갑·보유 행(여러 회원이면 회원 ID 오름차순).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BotOrderService {

    private final PlayerRepository playerRepository;
    private final OrderRepository orderRepository;
    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    private final OrderService orderService;
    private final ValueTradingCycleOrderRepository valueTradingCycleOrderRepository;
    private final MarketMakerStrategy marketMakerStrategy;
    private final Clock clock;
    private final BotOrderSignalRepository botOrderSignalRepository;
    private final BotDecisionService botDecisionService;
    private final BotConfigRepository botConfigRepository;
    private final BotContextFactory botContextFactory;
    private final BotInputLifecycle botInputLifecycle;
    private final ObjectMapper objectMapper;
    private final BotOrderPriceCalculator orderPriceCalculator = new BotOrderPriceCalculator();

    /**
     * 선수 락 아래 최신 자산으로 전략을 판단하고, 커밋 후 별도 접수할 의도를 반환한다.
     * <p>
     * <b>왜 있나</b> — 모멘텀·패닉은 틱 시작 스냅샷이 아니라 "이 선수 락을 잡은 지금"의 자산·근거로 판단해야
     * 다른 주문과 엇갈리지 않는다. 판단과 그 결과 저장을 한 트랜잭션으로 묶고, 실제 접수는 커밋 뒤 따로 한다(BOT-DESIGN §7.4).
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(모멘텀·패닉 봇 차례마다). 반환한 ID마다 {@link #submitBotSignal(long, long, long, BotStrategy)}를 부른다.
     * <b>흐름</b>
     * <ol>
     *   <li>선수 락 → 처음 관리 방식으로 넘어오는 봇이면 {@code initializeBotOrderManagement}.</li>
     *   <li>지갑·보유를 다시 읽어 이 봇만의 새 스냅샷을 만들고 Context를 조립한다.</li>
     *   <li>전략을 평가하고 {@link #applyBotDecision}으로 취소·상태·관측·근거를 저장한다.</li>
     *   <li>커밋이 성공한 뒤에만 Factory 메모리에 평점 관측을 확정하도록 예약한다.</li>
     * </ol>
     *
     * @param snapshot 틱 시작 공유 스냅샷. 이 봇의 자산과 기준가만 지금 값으로 바꿔 쓴다
     * @param allowNewOrders LOW 비참여 틱이면 거짓 — 기존 근거 검사만 하고 새 기회는 만들지 않는다
     * @param quantityPercent 고정 의도의 수량·예산 배율(%). HIGH 100
     * @return 접수할 PENDING 근거 ID(이번에 만든 것과 이전에 남은 것 모두)
     */
    @Transactional
    public List<Long> evaluateBotDecision(BotConfig bot,
                                         TickSnapshot snapshot,
                                         BotStrategy strategy,
                                         boolean allowNewOrders, long quantityPercent) {
        long botId = bot.getBotId();
        long playerId = bot.getPlayer().getId();

        /*
            1단계: 선수 락을 잡는다.
                  근거 관리 방식으로 처음 넘어오는 봇이면 여기서 한 번 전환한다
         */
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        initializeBotOrderManagement(bot);

        // 최초 가격 선택에 아직 게시되지 않은 MM 재고를 쓰지 않도록, 판단 전에 실제 주문을 갱신한다.
        marketMakerStrategy.manageOrders(player);

        /*
            2단계: 이 봇의 지갑·보유를 다시 읽는다.
                  판단 자료는 선수 락 아래 읽기만 한다. 취소·접수의 계좌 잠금은 주문 잠금 뒤에 맡긴다
         */
        Wallet wallet = walletRepository.findById(botId)
                .orElseThrow(() -> new IllegalStateException("bot wallet missing"));
        Holding holding = holdingRepository.findById(new HoldingId(botId, playerId))
                .orElse(null);

        /*
            3단계: 이 봇의 자산 스냅샷을 만든다.
                  총자산 = 가용 + 예약. 예약분을 따로 넘겨 전략이 신규 주문에는 가용분만 쓰게 한다
         */
        AssetSnapshot asset = new AssetSnapshot(
                Math.addExact(wallet.getBalance(), wallet.getLockedBalance()),
                holding == null ? 0L : Math.addExact(holding.getQuantity(), holding.getLockedQuantity()),
                wallet.getLockedBalance(),
                holding == null ? 0L : holding.getLockedQuantity());

        /*
            4단계: 틱 시작 뒤 체결이 있었을 수 있으니 이 선수의 기준가만 락 아래 최신 체결가로 바꾼다
         */
        long referencePricePt = orderService.referencePrice(playerId);
        TickSnapshot fresh = snapshot.forOrderDecision(clock.instant(), botId, asset, playerId, referencePricePt);

        /*
            5단계: 새 스냅샷으로 Context를 만들어 전략을 평가하고,
                  취소·판단 상태·관측·근거를 같은 트랜잭션에 저장한다
         */
        BotContext context = botContextFactory.createForOrderDecision(bot, fresh, allowNewOrders);
        Decision decision = strategy.evaluate(context);
        List<Long> pending = applyBotDecision(botId, playerId, bot.getStrategy(), decision, quantityPercent);

        /*
            6단계: 롤백되면 입력을 소비하지 않은 것이므로, 메모리 관측 표시는 커밋 성공 뒤에만 한다
         */
        if (context != null && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            botInputLifecycle.markRatingObserved(context);
                        }
                    });
        }
        return pending;
    }

    /**
     * 선수 락 안에서만 전환한다. 기존 기간 설정·계정·자산은 그대로 두고 미연결 옛 주문만 정리한다.
     * <p>
     * <b>왜 있나</b> — 근거 관리 방식 이전에 상장된 봇은 {@code horizon} 설정도 근거 행도 없다. 처음 한 번만
     * 새 방식에 맞게 설정을 채우고, 근거 없이 남은 옛 주문을 취소한 뒤 전환 시각을 params에 남긴다.
     * <b>호출하는 곳</b> — {@link #evaluateBotDecision}(매번 부르지만 {@code signalManagementStartedAt}가 있으면 바로 끝난다).
     * <b>흐름</b>
     * <ol>
     *   <li>모멘텀이면서 {@code horizon}이 없으면, 이 종목의 모멘텀 봇 전체에 ID 순으로 SHORT 5·MEDIUM 5·LONG 나머지를 한 번에 배정한다.</li>
     *   <li>이 봇의 근거에 연결되지 않은 활성 주문을 취소한다.</li>
     *   <li>{@code signalManagementStartedAt}을 기록한다. 이 시각 이전 사건은 패닉 입력으로 노출하지 않는다.</li>
     * </ol>
     */
    private void initializeBotOrderManagement(BotConfig bot) {
        /*
            1단계: 이미 전환한 봇이면 바로 끝낸다
         */
        ObjectNode params = (ObjectNode) objectMapper.readTree(bot.getParams());
        if (params.has("signalManagementStartedAt")) return;

        long playerId = bot.getPlayer().getId();

        /*
            2단계: 기간이 없는 모멘텀 봇이면 이 종목의 모멘텀 봇 전체에 기간을 배정한다.
                  은퇴 봇까지 포함한 ID 순으로 배정해야, 어떤 봇이 먼저 전환되든 같은 봇이 같은 기간을 받는다
         */
        if (bot.getStrategy() == BotStrategyType.MOMENTUM && !params.has("horizon")) {
            List<BotConfig> momentumBots = botConfigRepository.findByPlayerIdOrderByBotIdAsc(playerId)
                    .stream()
                    .filter(candidate -> candidate.getStrategy() == BotStrategyType.MOMENTUM)
                    .toList();

            for (int index = 0; index < momentumBots.size(); index++) {
                BotConfig candidate = momentumBots.get(index);
                ObjectNode existing = (ObjectNode) objectMapper.readTree(candidate.getParams());

                if (!existing.has("horizon")) {
                    existing.put("horizon", index < 5 ? "SHORT" : index < 10 ? "MEDIUM" : "LONG");
                    existing.remove("lookbackTicks");
                    existing.remove("threshold");
                    candidate.recordParams(existing.toString());
                    botConfigRepository.save(candidate);
                }

                // 지금 판단 중인 봇이면 방금 고친 params를 이어서 쓴다.
                if (candidate.getBotId().equals(bot.getBotId())) params = existing;
            }

            if (!params.has("horizon"))
                throw new IllegalStateException("momentum bot missing from stable allocation");
        }

        /*
            3단계: 이 봇의 근거에 연결되지 않은 옛 활성 주문을 취소한다
         */
        Set<Long> linkedOrderIds = botOrderSignalRepository.findByBotIdAndPlayerIdOrderByIdAsc(bot.getBotId(), playerId)
                .stream()
                .map(BotOrderSignal::getOrderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                        bot.getBotId(), playerId, List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED))
                .stream()
                .filter(order -> !linkedOrderIds.contains(order.getId()))
                .forEach(order -> orderService.cancelOrder(bot.getBotId(), order.getId(), OrderEventPolicy.SUPPRESS));

        /*
            4단계: 전환 시각을 params에 남긴다.
                  이 시각 이전 사건은 패닉 입력으로 노출하지 않는다
         */
        params.put("signalManagementStartedAt", clock.instant().toString());
        bot.recordParams(params.toString());
        botConfigRepository.save(bot);

        log.info("Bot order management initialized. botId={}, playerId={}", bot.getBotId(), playerId);
    }

    /**
     * 판단·취소·관측과 고정 의도를 커밋하고 별도 접수할 PENDING ID를 반환한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #evaluateBotDecision}(LOW 배율 적용), {@link #submitBotSignal(long, long, long, BotStrategy)}
     * (접수 직전 재검증, 배율 100 — 새 근거는 만들지 않고 무효화만 반영하는 용도).
     * <b>흐름</b>
     * <ol>
     *   <li>선수 락 → 전략이 지목한 기존 주문을 소유자·종목 확인 뒤 취소한다. 취소가 실패하면 아래 저장도 모두 롤백된다.</li>
     *   <li>{@code BotDecisionService}가 같은 트랜잭션에서 모멘텀·패닉 판단 상태를 저장한다.</li>
     *   <li>판단 서비스가 아직 기록되지 않은 입력 관측을 저장한다.</li>
     *   <li>새 근거만 LOW 수량·예산을 확정하고 실제 반대 잔량으로 지정가를 선택한 뒤, 판단 서비스에 저장을 맡긴다.</li>
     *   <li>이 봇·종목의 모든 PENDING ID를 돌려준다.</li>
     * </ol>
     *
     * @param strategy {@code bot_config.strategy}({@code MOMENTUM}·{@code PANIC})
     * @param quantityPercent 새 근거의 수량·예산 배율(%). 0주가 되면 SKIPPED({@code ZERO_QUANTITY})
     */
    @Transactional
    public List<Long> applyBotDecision(long botId, long playerId, BotStrategyType strategy, Decision decision,
                                      long quantityPercent) {
        /*
            1단계: 선수 락을 잡고, 이번 판단에 쓸 시각을 정한다
         */
        playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        Instant now = clock.instant();

        /*
            2단계: 전략이 지목한 기존 주문을 취소한다.
                  취소가 실패하면 새 판단·관측·예산도 함께 저장하지 않는다
         */
        orderService.cancelOrders(playerId, Map.of(botId, decision.cancelOrderIds()), OrderEventPolicy.SUPPRESS);

        /*
            3단계: 판단 상태·관측·근거를 저장하고 접수할 PENDING ID를 돌려준다.
                  저장은 같은 트랜잭션에 참여한다. 저장 실패 시 앞선 취소·예약 해제도 함께 롤백된다
         */
        Decision fixedDecision = prepareNewSignals(botId, playerId, decision, quantityPercent);
        return botDecisionService.saveDecision(botId, playerId, strategy, fixedDecision, now);
    }

    /**
     * 새 근거에만 배율·최초 가격을 적용한다. 기존 PENDING·게시 주문·종료 의도는 다시 계산하지 않는다.
     * <p><b>왜 저장 전에 가격을 고르나</b>: 전략은 "최대 이 가격까지"라는 한도만 정한다. 실제로 걸 지정가는 지금 호가창의
     * 반대 잔량을 보고 정해야, 한도까지 비싸게 사지 않고 필요한 만큼만 채울 수 있다.
     * 고른 결과는 근거 JSON에 함께 남겨 나중에 왜 그 가격이었는지 볼 수 있게 한다.
     * <p><b>흐름</b>(근거마다)
     * <ol>
     *   <li>무효화 요청이거나 이미 저장된 근거면 그대로 넘긴다.</li>
     *   <li>LOW 배율로 수량·예산을 줄이고, 0주가 되면 SKIPPED로 바꾼다.</li>
     *   <li>PENDING이면 접수 범위와 반대 호가를 읽어 최초 지정가를 고른다. 범위가 겹치지 않으면 원래 의도를 둔다.</li>
     * </ol>
     * 호출: {@link #applyBotDecision}(3단계).
     *
     * @return 고정한 근거로 바꾼 판단. 새 주문 목록은 PENDING 근거의 의도로 다시 만든다
     */
    private Decision prepareNewSignals(long botId, long playerId, Decision decision, long quantityPercent) {
        List<Signal> fixedSignals = new ArrayList<>();

        for (Signal proposed : decision.signals()) {
            /*
                1단계: 이미 저장된 근거의 가격·예산은 보존한다. 무효화 요청도 가격 선택 없이 저장 단계로 넘긴다
             */
            if (proposed.status() == BotOrderSignalStatus.INVALIDATED
                    || botOrderSignalRepository.findByBotIdAndSignalKey(botId, proposed.key()).isPresent()) {
                fixedSignals.add(proposed);
                continue;
            }

            /*
                2단계: 새 근거에 LOW 배율을 적용해 고정 수량·예산을 정한다.
                수량·예산 모두 내림으로 적용하고, 0주를 1주로 늘리지 않는다(BOT-DESIGN §4.5).
                패닉의 사건·평점 예산은 원래 판단 값을 유지하며, 싼 지정가의 차액을 재배정하지 않는다.
             */
            OrderIntent intent = proposed.intent();
            long budget = proposed.budgetUnit();
            BotOrderSignalStatus status = proposed.status();
            BotDecisionReason reason = proposed.reason();
            if (intent != null && quantityPercent != 100L) {
                long quantity = Math.multiplyExact(intent.quantity(), quantityPercent) / 100L;
                budget = Math.multiplyExact(budget, quantityPercent) / 100L;
                intent = intent.withQuantity(quantity);
                if (quantity == 0L) {
                    status = BotOrderSignalStatus.SKIPPED;
                    reason = BotDecisionReason.ZERO_QUANTITY;
                }
            }

            Signal fixed = proposed.withFixedIntent(intent, budget, status, reason);

            /*
                3단계: 수량이 정해진 신규 PENDING만 최신 실제 잔량을 읽어 최초 지정가를 고른다.
                      조회 실패는 전파해 판단 전체를 롤백한다
             */
            if (status == BotOrderSignalStatus.PENDING && intent != null && intent.quantity() > 0L) {
                // 전략 한도와 지금 접수 범위가 겹치는지 먼저 본다.
                PriceBand band = orderService.priceBand(playerId);
                boolean limitValid = intent.side() == OrderSide.BUY
                        ? Math.min(intent.price(), band.upperPt()) >= Math.max(1L, band.lowerPt())
                        : Math.max(intent.price(), Math.max(1L, band.lowerPt())) <= band.upperPt();

                if (limitValid) {
                    long effectiveLimitPt = orderPriceCalculator.effectiveLimitPt(
                            intent.side(), intent.price(), band.lowerPt(), band.upperPt());
                    String counterSide = intent.side() == OrderSide.BUY ? OrderSide.SELL.name() : OrderSide.BUY.name();
                    List<OrderRepository.OrderBookLevel> levels = orderRepository.findOppositePriceLevels(
                            playerId, botId, counterSide, effectiveLimitPt);
                    PriceSelection selection = orderPriceCalculator.selectPrice(intent.side(), intent.price(),
                            band.lowerPt(), band.upperPt(), intent.quantity(), levels);
                    fixed = fixed.withPriceSelection(selection);
                    log.debug("Bot initial price selected. botId={}, playerId={}, signalKey={}, selection={}",
                            botId, playerId, proposed.key(), selection);
                }
                // 범위가 겹치지 않으면 원래 고정 의도를 보존하고 기존 접수 단계의 거절·보류 정책을 따른다.
            }

            fixedSignals.add(fixed);
        }

        return decision.withFixedSignals(fixedSignals);
    }

    /**
     * 선수·의도 락 아래 같은 고정 의도를 접수한다. 정상 거절은 종료, 처리 실패는 롤백한다.
     * <p>
     * 판단 커밋과 접수 사이에 근거가 사라졌을 수 있으므로, 아직 주문과 연결되지 않은 의도는 접수 직전에 근거를 다시 검사한다.
     * <b>호출하는 곳</b> — {@code BotEngine.tick}({@link #evaluateBotDecision}이 돌려준 PENDING마다).
     * <b>흐름</b>
     * <ol>
     *   <li>선수 락 → 근거 락 → 소유자·PENDING 확인.</li>
     *   <li>미연결이면: 봇 은퇴·OFF는 잔량 정리로 끝낸다. 아니면 새 Context로 전략을 다시 평가해 무효화만 반영한다
     *       (패닉은 새 입력을 소비하지 않도록 평점·관측을 비우고 신규 판단도 막는다).</li>
     *   <li>공통 접수 코어 {@link #submitBotSignal(long, long, long)}를 부른다.</li>
     * </ol>
     */
    @Transactional
    public void submitBotSignal(long botId, long playerId, long signalId,
                                BotStrategy strategy) {
        /*
            1단계: 선수 락 → 근거 락을 잡고, 이 봇·종목의 PENDING 근거인지 확인한다
         */
        playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        BotOrderSignal signal = botOrderSignalRepository.findWithLockById(signalId)
                .orElseThrow(() -> new IllegalStateException("bot signal missing"));
        if (signal.getBotId() != botId || signal.getPlayerId() != playerId)
            throw new IllegalStateException("signal owner mismatch");
        if (signal.getStatus() != BotOrderSignalStatus.PENDING)
            return;

        /*
            2단계: 아직 주문과 연결되지 않은 근거만 접수 직전에 다시 검사한다.
                  성공 여부 확인은 새 자료 검사보다 먼저다. 이미 연결된 주문은 재접수하지 않는다
         */
        if (signal.getOrderId() == null) {
            // 은퇴했거나 종목이 OFF면 접수하지 않고 남은 주문·근거를 정리한다.
            BotConfig bot = botConfigRepository.findById(botId)
                    .orElseThrow(() -> new IllegalStateException("bot missing"));
            if (bot.getStatus() == BotLifecycleStatus.RETIRED
                    || bot.getPlayer().getBotIntensity() == BotIntensity.OFF) {
                cancelActiveOrders(botId, playerId);
                return;
            }

            // 이 봇 하나만으로 스냅샷을 만든다. 다른 봇의 관측을 모르므로 종료 경기 메모리 정리는 하지 않는다.
            TickSnapshot snapshot = botContextFactory.loadTickSnapshot(List.of(bot), clock.instant());
            BotContext context = botContextFactory.createForOrderDecision(bot, snapshot, false);

            if (context != null && context.panicInput() != null) {
                // 접수 직전 검증은 새 기회를 소비하지 않는다. 새 입력은 다음 엔진 판단에 남긴다.
                context = context.forPanicValidation();
            }

            /*
                재검증 결과(무효화·판단 상태)만 반영된다. 신규 판단을 막았으니 새 근거는 생기지 않는다.
                이 의도가 끝났으면 아래 코어가 바로 돌아온다
             */
            applyBotDecision(botId, playerId, bot.getStrategy(), strategy.evaluate(context), 100L);
        }

        /*
            3단계: 공통 접수 코어로 넘긴다
         */
        submitBotSignal(botId, playerId, signalId);
    }

    /**
     * 고정 의도 접수의 공통 코어. 호출자는 근거 재검증을 먼저 수행한다.
     * <p>
     * <b>호출하는 곳</b> — {@link #submitBotSignal(long, long, long, BotStrategy)}(재검증 뒤).
     * <b>흐름</b>
     * <ol>
     *   <li>선수 락 → 근거 락. PENDING이 아니면 끝낸다.</li>
     *   <li>이미 주문이 연결돼 있으면(이전 응답 유실) 주문 존재만 확인하고 PLACED로 바꾼다. 다시 접수하지 않는다.</li>
     *   <li>종목이 거래 중이 아니면 무효화한다.</li>
     *   <li>패닉은 같은 방향 활성 근거가 이미 3건이면 거절한다.</li>
     *   <li>MM 사전 정합화 → {@code OrderService.checkOrderSubmission}으로 정상 거절을 먼저 판정한다(패닉만 REJECTED, 모멘텀은 PENDING 유지).</li>
     *   <li>통과하면 고정 가격·수량·수수료율로 접수하고, 매칭 전에 근거를 주문에 연결한다 → PLACED → MM 사후 정합화.</li>
     * </ol>
     * 예외가 나면 이 트랜잭션만 롤백돼 같은 PENDING이 다음 틱에 다시 시도된다.
     */
    @Transactional
    public void submitBotSignal(long botId, long playerId, long signalId) {
        /*
            1단계: 선수 락 → 근거 락을 잡고, 이 봇·종목의 PENDING 근거인지 확인한다.
                  접수 재시도와 종료 확정이 같은 선수·의도 락 순서를 따른다
         */
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        BotOrderSignal signal = botOrderSignalRepository.findWithLockById(signalId)
                .orElseThrow(() -> new IllegalStateException("bot signal not found. id=" + signalId));

        if (signal.getBotId() != botId || signal.getPlayerId() != playerId) {
            throw new IllegalStateException("bot signal owner does not match");
        }
        if (signal.getStatus() != BotOrderSignalStatus.PENDING) {
            return;
        }

        /*
            2단계: 이미 주문이 연결돼 있으면 PLACED로 바꾸고 끝낸다.
                  응답 유실 뒤에는 기존 연결을 먼저 확인한다. 조회 실패를 미접수로 바꾸지 않는다
         */
        if (signal.getOrderId() != null) {
            orderRepository.findById(signal.getOrderId())
                    .orElseThrow(() -> new IllegalStateException("linked order not found"));
            signal.placed(clock.instant());
            return;
        }

        /*
            3단계: 거래 중이 아닌 종목이면 근거를 끝낸다
         */
        if (player.getStatus() != PlayerStatus.LISTED) {
            signal.invalidate(BotDecisionReason.PLAYER_NOT_LISTED, clock.instant());
            log.info("Bot signal invalidated. botId={}, signalId={}, reason={}",
                    botId, signalId, BotDecisionReason.PLAYER_NOT_LISTED);
            return;
        }

        /*
            4단계: 패닉은 같은 방향 활성 근거가 이미 3건이면 거절한다.
                  다른 접수 사이에 방향별 활성 한도가 달라질 수 있으므로 같은 선수 락에서 다시 확인한다.
                  같은 방향의 다른 활성 근거 수 — 미접수 PENDING과, 연결 주문이 아직 잔량을 남긴 PLACED
         */
        long activeCount = botOrderSignalRepository.findByBotIdAndPlayerIdOrderByIdAsc(botId, playerId)
                .stream()
                .filter(other -> !Objects.equals(other.getId(), signal.getId()) && other.getSide() == signal.getSide())
                .filter(other -> other.getStatus() == BotOrderSignalStatus.PENDING
                        || other.getStatus() == BotOrderSignalStatus.PLACED
                        && other.getOrderId() != null
                        && orderRepository.findById(other.getOrderId())
                                .map(order -> (order.getStatus() == OrderStatus.NEW
                                        || order.getStatus() == OrderStatus.PARTIALLY_FILLED)
                                        && order.getRemainingQuantity() > 0L)
                                .orElseThrow(() -> new IllegalStateException("linked order missing")))
                .count();

        if (signal.getStrategy() == BotStrategyType.PANIC && activeCount >= 3L) {
            signal.reject(BotDecisionReason.ORDER_LIMIT, clock.instant());
            log.info("Bot signal rejected. botId={}, signalId={}, reason={}, activeCount={}",
                    botId, signalId, BotDecisionReason.ORDER_LIMIT, activeCount);
            return;
        }

        /*
            5단계: MM 호가를 먼저 맞추고, 접수 가능 여부를 검사한다.
                  정상 거절은 예약 변경 전에 결과로 처리한다. 기술적 실패는 예외를 전파해 접수만 롤백한다
         */
        marketMakerStrategy.manageOrders(player);

        OrderRequest request = new OrderRequest(playerId, signal.getSide(), signal.getPricePt(), signal.getQuantity());
        OrderValidationResult validationResult = orderService.checkOrderSubmission(botId, request, signal.getBudgetUnit());

        if (validationResult.rejectionReason() != null) {
            if (signal.getStrategy() == BotStrategyType.PANIC) {
                signal.reject(BotDecisionReason.fromRejectionReason(validationResult.rejectionReason()), clock.instant());
            }
            log.info("Bot signal not submitted. botId={}, signalId={}, strategy={}, rejectionReason={}",
                    botId, signalId, signal.getStrategy(), validationResult.rejectionReason());
            return;
        }

        /*
            6단계: 고정 가격·수량·수수료율로 접수하고 PLACED로 바꾼 뒤 MM 호가를 다시 맞춘다.
                  기존 지정가 코어에서 주문 저장 직후, 즉시 매칭 전에 같은 근거를 연결한다
         */
        orderService.placeOrder(botId, request, OrderEventPolicy.SUPPRESS,
                savedOrder -> signal.link(savedOrder.getId(), clock.instant()), validationResult.feeRateBp());
        signal.placed(clock.instant());
        log.debug("Bot signal placed. botId={}, signalId={}, orderId={}", botId, signalId, signal.getOrderId());

        marketMakerStrategy.manageOrders(player);
    }

    /**
     * 수량 기반 MM 종목의 MM 호가를 선수 락 아래에서 정합화한다. 새 MM 상태가 없는 종목이면 아무것도 하지 않는다.
     * <p><b>호출하는 곳</b>
     * <ul>
     *   <li>{@code MarketMakerStrategy.manageOrders} ← {@code BotEngine.tick}: 새 MM 봇 차례. 시작·복구·설정 전환·배당으로 바뀐 자산을 반영한다.</li>
     *   <li>{@link #onOrderSubmissionStarted}: 사용자 주문 전</li>
     *   <li>{@link #onOrderBookChanged}: 사용자 주문 후, 취소 후</li>
     * </ul>
     *
     * @param playerId 종목 ID
     */
    @Transactional
    public void manageMarketMakerOrders(long playerId) {
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        marketMakerStrategy.manageOrders(player);
    }

    /**
     * 봇 한 명이 담당 선수에 낸 활성 주문을 모두 취소하고 예약 자산을 해제한다.
     * <p>
     * {@link OrderService#cancelOrder(long, long)}는 사용자가 취소할 주문 ID 하나를 알고 호출하는
     * 단건 경로다.<br>반면 {@code BotEngine}은 봇 회원 ID와 담당 선수 ID만 알고 있으며,
     * OFF·은퇴 등 그 조합의 주문 관리를 끝낼 때 활성 주문을 모두 정리한다.<br>Engine이 주문을
     * 직접 조회해 {@code cancelOrder}를 반복 호출하면 활성 주문을 고르는 책임이 Engine으로
     * 새고, 주문마다 트랜잭션이 끝나 뒤쪽 취소가 실패했을 때 앞쪽 주문만 취소될 수 있다.
     * <br><br><b>그래서 이 메서드가 대상 조회·근거 종료와 OrderService의 전체 취소·예약 해제를 한 트랜잭션으로 묶는다.</b>
     * <p>
     * 단건 취소와 같은 player 락을 먼저 잡되, 지갑·보유 행은 방향별 합계를 계산한 뒤
     * 한 번씩만 잠근다. 미접수 PENDING 근거도 종료하되 이미 체결된 물량은 유지한다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick}(OFF·은퇴, 기존 MM·Value 일반 경로),
     * {@link #cancelExpiredBotOrders}(OFF·은퇴 대상). 유효한 모멘텀·패닉의 매 틱 선취소로 쓰지 않는다.
     *
     * @param memberId 봇 회원 ID
     * @param playerId 담당 선수 ID
    */
    @Transactional
    public void cancelActiveOrders(long memberId, long playerId) {
        /*
            1단계: 선수 락을 잡고, 이 봇·종목의 활성 주문을 잠근다
         */
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        List<Order> activeOrderList = orderRepository
                .findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                        memberId, playerId, List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED));

        /*
            2단계: 이 봇·종목의 근거를 모두 끝낸다.
                  미접수 PENDING도 끝내고, 이미 체결된 물량은 그대로 둔다
         */
        botOrderSignalRepository.findByBotIdAndPlayerIdOrderByIdAsc(memberId, playerId)
                .forEach(signal -> signal.invalidate(BotDecisionReason.BOT_STOPPED, clock.instant()));

        /*
            3단계: 활성 주문이 있으면 공통 주문 서비스로 한 번에 취소하고 MM 호가를 다시 맞춘다
         */
        if (activeOrderList.isEmpty()) return;

        orderService.cancelActiveOrders(memberId, playerId, OrderEventPolicy.SUPPRESS);
        marketMakerStrategy.manageOrders(player);

        log.info("Bot active orders cancelled. botId={}, playerId={}, orderCount={}",
                memberId, playerId, activeOrderList.size());
    }

    /**
     * TTL은 미관리 주문에만 적용한다. OFF·은퇴는 수명과 무관하게 정상 잔량 취소한다.
     * <p>
     * 조회 쿼리와 지금 사이에 상태가 바뀌었을 수 있어 선수 락 아래에서 대상을 다시 고른다.
     * <b>호출하는 곳</b> — {@code BotOrderCleanupScheduler.tick}(회원·종목 조합마다).
     * <b>흐름</b>
     * <ol>
     *   <li>종목 OFF나 은퇴 봇이면 {@link #cancelActiveOrders}로 모두 정리하고 끝낸다.</li>
     *   <li>모멘텀·패닉 봇이면 근거가 주문 수명을 관리하므로 아무것도 하지 않는다.</li>
     *   <li>그 밖에는 기준 시각보다 오래됐고 근거·Value 회차에 연결되지 않은 주문만 취소한 뒤 MM을 정합화한다.</li>
     * </ol>
     *
     * @param createdBefore 이 시각보다 먼저 접수된 주문만 만료로 본다
     */
    @Transactional
    public void cancelExpiredBotOrders(long memberId, long playerId, Instant createdBefore) {
        /*
            1단계: 선수 락 아래에서 대상을 다시 고른다.
                  종목 OFF나 은퇴 봇이면 수명과 무관하게 모두 정리하고 끝낸다
         */
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        BotConfig bot = botConfigRepository.findById(memberId).orElse(null);

        if (player.getBotIntensity() == BotIntensity.OFF
                || bot != null && bot.getStatus() == BotLifecycleStatus.RETIRED) {
            cancelActiveOrders(memberId, playerId);
            return;
        }

        /*
            2단계: 모멘텀·패닉 봇은 근거가 주문 수명을 관리하므로 여기서 건드리지 않는다
         */
        if (bot != null && (bot.getStrategy() == BotStrategyType.MOMENTUM || bot.getStrategy() == BotStrategyType.PANIC)) return;

        /*
            3단계: 기준 시각보다 오래됐고, 근거에도 Value 회차에도 연결되지 않은 주문만 취소한다
         */
        Set<Long> linked = botOrderSignalRepository.findByBotIdAndPlayerIdOrderByIdAsc(memberId, playerId)
                .stream()
                .map(BotOrderSignal::getOrderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        for (Order order : orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                memberId, playerId, List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED))) {
            if (order.getCreatedAt().isBefore(createdBefore)
                    && !linked.contains(order.getId())
                    && !valueTradingCycleOrderRepository.existsById(order.getId())) {
                orderService.cancelOrder(memberId, order.getId(), OrderEventPolicy.SUPPRESS);
            }
        }

        /*
            4단계: 취소가 끝난 호가창에 MM 호가를 다시 맞춘다
         */
        marketMakerStrategy.manageOrders(player);
    }

    /**
     * 종목의 모든 봇 활성 주문을 취소하고 회원별 예약 자산을 해제한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ListingService.changeBotIntensity}(관리자가 종목 봇 강도를 바꿀 때).
     * 주문은 회원 ID 순으로 잠겨 오고, 지갑·보유 행도 회원 ID 오름차순({@code TreeMap}·{@code TreeSet})으로 잠가 체결 경로와 교착하지 않는다.
     *
     * @param playerId 봇 주문을 정리할 선수 ID
     */
    @Transactional
    public void cancelActiveBotOrders(long playerId) {
        /*
            1단계: 체결·신규 주문과 같은 선수 락으로 취소 대상을 고정한다
         */
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        /*
            2단계: 수량 기반 MM의 지속 호가는 여기서 지우지 않는다.
                  OFF면 아래 정합화가 정상 취소하고, LOW면 그대로 유지한다
         */
        Long findMarketMakerId = marketMakerStrategy.findMarketMakerId(playerId).orElse(null);

        /*
            3단계: 강도에 따라 근거를 정리한다.
                  LOW 전환은 근거가 살아 있는 접수 주문을 유지하고, OFF 전환은 모든 근거를 끝낸다
         */
        List<BotOrderSignal> signals = botOrderSignalRepository.findByPlayerIdOrderByIdAsc(playerId);

        Set<Long> preservedOrderIds = player.getBotIntensity() == BotIntensity.LOW
                ? signals.stream()
                        .filter(signal -> signal.getStatus() == BotOrderSignalStatus.PLACED)
                        .map(BotOrderSignal::getOrderId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet())
                : Set.of();

        if (player.getBotIntensity() == BotIntensity.OFF) {
            signals.forEach(signal -> signal.invalidate(BotDecisionReason.BOT_STOPPED, clock.instant()));
        }

        /*
            4단계: 이 종목의 봇 활성 주문 중 MM 주문과 유지할 주문을 뺀 나머지를 취소 대상으로 고른다
         */
        List<Order> activeOrderList = orderRepository
                .findWithLockByPlayerIdAndBotRoleAndStatusInOrderByMemberIdAscCreatedAtAscIdAsc(
                        playerId,
                        List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED)
                )
                .stream()
                .filter(order -> !order.getMember().getId().equals(findMarketMakerId))
                .filter(order -> !preservedOrderIds.contains(order.getId()))
                .toList();

        /*
            5단계: 회원별로 묶어 한 번에 취소한다.
                  대상 선택은 봇 정책이 하고, 주문 취소·예약 해제는 공통 주문 서비스가 한다
         */
        Map<Long, List<Long>> orderIdsByMemberId = activeOrderList.stream()
                .collect(Collectors.groupingBy(order -> order.getMember().getId(),
                        TreeMap::new, Collectors.mapping(Order::getId, Collectors.toList())));

        orderService.cancelOrders(playerId, orderIdsByMemberId, OrderEventPolicy.SUPPRESS);

        /*
            6단계: 강도 전환을 MM 호가에 반영한다.
                  OFF면 MM 주문을 정상 취소하고, LOW면 자산이 허용하는 호가를 유지한다
         */
        marketMakerStrategy.manageOrders(player);

        log.info("Bot orders cancelled for intensity change. playerId={}, intensity={}, cancelledOrderCount={}, preservedOrderCount={}",
                playerId, player.getBotIntensity(), activeOrderList.size(), preservedOrderIds.size());
    }

    /**
     * 일반 주문의 검증·예약 전에 MM 호가를 갱신한다.
     * 같은 스레드와 기존 주문 트랜잭션에서 실행하며, 실패는 명령 전체로 전파한다.
     * <p><b>왜 주문 전에 하나</b>
     * <ul>
     *   <li>새 주문이 들어오기 전에 MM 호가를 최신 N·자산으로 맞춰 둔다.</li>
     *   <li>그래야 상장 직후나 재시작 뒤에도 사용자 주문이 빈 호가창을 보지 않는다.</li>
     * </ul>
     * <p><b>트랜잭션</b>: {@code MANDATORY}라 주문 트랜잭션 밖에서는 실행되지 않는다.
     * <p><b>보내는 곳</b>: {@code OrderService} 내부 접수 경로. {@code PUBLISH}일 때만 보낸다.
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onOrderSubmissionStarted(OrderSubmissionStarted event) {
        manageMarketMakerOrders(event.playerId());
    }

    /**
     * 접수·체결 또는 취소·예약 해제가 끝난 호가창을 MM에 반영한다.
     * MM 자신의 주문은 이벤트를 발행하지 않아 갱신 흐름에 다시 진입하지 않는다.
     * <p><b>왜 다시 맞추나</b>
     * <ul>
     *   <li>체결이 나면 MM 순판매량 N이 바뀐다.</li>
     *   <li>취소가 나면 취소된 자리만큼 호가창이 빈다.</li>
     *   <li>둘 다 MM 호가를 다시 계산해야 한다.</li>
     * </ul>
     * <p><b>보내는 곳</b>: {@code OrderService}의 접수·단건 취소·일괄 취소 경로. {@code PUBLISH}일 때만 보낸다.
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onOrderBookChanged(OrderBookChanged event) {
        manageMarketMakerOrders(event.playerId());
    }
}
