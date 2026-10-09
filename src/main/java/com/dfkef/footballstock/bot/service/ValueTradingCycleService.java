package com.dfkef.footballstock.bot.service;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.ValueBotState;
import com.dfkef.footballstock.bot.domain.ValueBotState.ForecastChange;
import com.dfkef.footballstock.bot.domain.ValueCycleStatus;
import com.dfkef.footballstock.bot.domain.ValueCycleType;
import com.dfkef.footballstock.bot.domain.ValueTradingCycle;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.repository.ValueBotStateRepository;
import com.dfkef.footballstock.bot.repository.ValueTradingCycleRepository;
import com.dfkef.footballstock.bot.repository.ValueTradingCycleOrderRepository;
import com.dfkef.footballstock.bot.strategy.BotStrategy;
import com.dfkef.footballstock.bot.strategy.BotOrderPriceCalculator;
import com.dfkef.footballstock.bot.dto.BotOrderPriceData.PriceSelection;
import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.strategy.ValueForecastCalculator;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Observation;
import com.dfkef.footballstock.bot.strategy.ValueInvestorStrategy;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.service.OrderExecutor;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.market.domain.OrderEventPolicy;
import com.dfkef.footballstock.bot.domain.ValueTradingCycleOrder;
import com.dfkef.footballstock.market.service.OrderValidator.PriceBand;
import com.dfkef.footballstock.player.domain.BotIntensity;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.domain.PlayerStatus;
import com.dfkef.footballstock.player.dto.StatScoreData.Stat;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository;
import com.dfkef.footballstock.player.repository.PlayerMatchStatRepository.ForecastObservationRow;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.service.StatScoreCalculator;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Value 전망 계산과 매매 회차 실행.
 * <p>
 * 전망은 상장 때 동결한 p₀·q₀에서 시작해, 검증된 FT 최종 스탯을 경기 시간순으로 접어 만든다.
 * 배당 지급(하루 뒤)을 기다리지 않고, 같은 {@code fixtureId + playerId}는 최신 최종본 한 건만 쓰므로
 * 정정·재시작·같은 FT 재수신이 관측을 중복하지 않는다.
 * <p>
 * 회차 판단은 선수 락 아래에서 사전 MM 정합화를 한 뒤, 자기 주문을 뺀 실제 최우선 반대 호가와 가용 자산으로 한다.
 * 주문은 {@link OrderService}로 내고 회차 ID를 연결한다. 판단 뒤 MM을 다시 정합화한다.
 * <p>
 * <b>왜 있나</b> — {@code ValueInvestorStrategy}의 신호·지정가 계산은 DB를 읽지 않는 순수 계산이다. 회차 행·연결 행·
 * 지갑·보유를 선수 락 아래에서 읽고 바꾸는 일은 트랜잭션이 필요하므로 이 서비스가 맡는다.
 * <p>
 * <b>호출하는 곳</b> — {@code BotEngine.tick}({@link #loadForecasts} 틱당 한 번, {@link #evaluate}·{@link #retire} 봇마다),
 * {@code BotSetupService}(설정 키).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ValueTradingCycleService {

    private final ValueBotStateRepository valueBotStateRepository;
    private final ValueTradingCycleRepository valueTradingCycleRepository;
    private final ValueTradingCycleOrderRepository valueTradingCycleOrderRepository;
    private final PlayerMatchStatRepository playerMatchStatRepository;
    private final PlayerRepository playerRepository;
    private final OrderRepository orderRepository;
    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    private final BotConfigRepository botConfigRepository;
    private final OrderExecutor orderExecutor;
    private final OrderService orderService;
    private final MarketMakerStrategy marketMakerStrategy;
    private final ValueForecastCalculator valueForecastCalculator;
    private final ValueInvestorStrategy valueInvestorStrategy;
    private final StatScoreCalculator statScoreCalculator;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final BotOrderPriceCalculator botOrderPriceCalculator = new BotOrderPriceCalculator();

    /**
     * 전망에 넣는 경기 상태 — FT와 최종 스탯이 확정된 경기. 배당 지급 취소({@code SETTLEMENT_CANCELED})도
     * 선수 실적은 유효하므로 포함한다. {@code VOID}와 진행 중 경기는 뺀다.
     */
    private static final List<FixtureStatus> OBSERVED_FIXTURE_STATUS_LIST = List.of(
            FixtureStatus.FINISHED, FixtureStatus.SETTLEMENT_HELD,
            FixtureStatus.SETTLED, FixtureStatus.SETTLEMENT_CANCELED);

    /** 호가창에 걸려 있는 주문 상태 — 신규와 부분 체결. */
    private static final List<OrderStatus> ACTIVE_STATUS_LIST = List.of(OrderStatus.NEW, OrderStatus.PARTIALLY_FILLED);
    /** 아직 닫히지 않은 회차 상태. 중단된 회차도 재개될 수 있어 함께 읽는다. */
    private static final List<ValueCycleStatus> LIVE_CYCLE_STATUS_LIST =
            List.of(ValueCycleStatus.OPEN, ValueCycleStatus.SUSPENDED);


    /**
     * VALUE 봇마다 현재 전망을 만든다. 같은 선수·αp·αq는 한 번만 접는다.
     * <p>
     * 이 Map에 들어간 봇은 회차 판단 대상이다. 봇 강도가 OFF여도 대상에 넣어
     * {@link #evaluate}가 주문 취소·회차 중단을 처리하게 한다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotEngine.tick} 3-1단계(틱당 한 번, 봇 순회 전).
     * <b>흐름</b>
     * <ol>
     *   <li>VALUE 전략 봇만 고른다.</li>
     *   <li>그 봇들이 맡은 선수의 FT 스탯을 한 번에 읽어 선수별 관측 목록으로 만든다.</li>
     *   <li>선수의 p₀·q₀와 봇의 αp·αq로 전망을 접는다. 같은 조합은 한 번만 계산해 나눠 쓴다.</li>
     * </ol>
     *
     * @param activeBotList 이번 틱의 활성 봇
     * @return 봇 ID별 현재 전망
     */
    @Transactional(readOnly = true)
    public Map<Long, Forecast> loadForecasts(List<BotConfig> activeBotList) {
        List<BotConfig> valueBotList = activeBotList.stream()
                .filter(bot -> bot.getStrategy() == BotStrategyType.VALUE)
                .toList();
        if (valueBotList.isEmpty()) {
            return Map.of();
        }

        Set<Long> playerIdSet = valueBotList.stream()
                .map(bot -> bot.getPlayer().getId())
                .collect(Collectors.toSet());

        // DB 조회를 먼저 끝내고, S를 계산해 선수별 관측 목록으로 만든다.
        Map<Long, List<Observation>> observationMap = playerMatchStatRepository
                .findForecastObservations(playerIdSet, OBSERVED_FIXTURE_STATUS_LIST)
                .stream()
                .collect(Collectors.groupingBy(ForecastObservationRow::getPlayerId,
                        Collectors.mapping(this::toObservation, Collectors.toList())));

        // 선수·αp·αq 조합마다 한 번 접고, 그 조합의 봇들에게 나눠 준다.
        Map<ForecastKey, Forecast> forecastByKey = new HashMap<>();
        Map<Long, Forecast> forecastByBotId = new HashMap<>();
        for (BotConfig bot : valueBotList) {
            Player player = bot.getPlayer();
            Long participationPpm = player.getParticipationBaselinePpm();
            // q₀는 p₀로 나눠 구하므로 p₀가 없거나 0이면 계산하지 않는다(fold가 첫 출전으로 복구한다).
            Long playingDividendUnit = participationPpm == null || participationPpm == 0L
                    ? null
                    : valueForecastCalculator.initialPlayingDividendUnit(
                            player.getDividendUnit(), player.getEs0BaselineMilli(), participationPpm);
            JsonNode params = objectMapper.readTree(bot.getParams());
            // alphaP·alphaQ를 따로 설정한 봇은 그 값을, 아니면 성향 공통 alpha를 쓴다(FORMULAS §9).
            String alphaPParam = params.has("alphaP") ? "alphaP" : "alpha";
            String alphaQParam = params.has("alphaQ") ? "alphaQ" : "alpha";
            ForecastKey key = new ForecastKey(
                    player.getId(), BotStrategy.rateBp(params, alphaPParam), BotStrategy.rateBp(params, alphaQParam));
            Forecast forecast = forecastByKey.computeIfAbsent(key, ignored -> valueForecastCalculator.fold(
                    participationPpm,
                    playingDividendUnit,
                    player.getDividendUnit(),
                    observationMap.getOrDefault(player.getId(), List.of()),
                    key.alphaPBp(),
                    key.alphaQBp()));
            forecastByBotId.put(bot.getBotId(), forecast);
        }
        return Map.copyOf(forecastByBotId);
    }

    /**
     * Value 봇 하나의 회차를 선수 락 아래에서 판단하고 주문한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>선수 락 → 사전 MM 정합화.</li>
     *   <li>설정 OFF·봇 OFF면 이 봇의 활성 주문을 정상 취소하고 열린 회차를 중단한다. 사용량·예산·목표는 보존한다.</li>
     *   <li>전망을 반영한다. 서로 다른 새 FT면 주문을 취소하고 회차를 닫는다. 같은 경기 정정이면 주문만 취소한다.
     *       중단했던 회차는 재개한다.</li>
     *   <li>자기 주문을 뺀 최우선 호가로 회차 종료(F 복귀)를 먼저 처리하고, 새 회차 시작을 본다.</li>
     *   <li>열린 회차에 활성 주문이 없고 남은 예산·목표가 있으며 시작 조건을 다시 만족하면 잔여분을 주문한다.</li>
     *   <li>사후 MM 정합화 → 보류 이유 기록.</li>
     * </ol>
     * <b>호출하는 곳</b> — {@code ValueInvestorStrategy.manageOrders} ← {@code BotEngine.tick}(봇 차례마다. LOW는 샘플링된 틱만).
     *
     * @param bot Value 봇
     * @param forecast {@link #loadForecasts}가 만든 이 봇의 현재 전망
     * @param intensityPercent 새 BUY 회차 예산 비율(%) — HIGH 100, LOW는 {@code bot_low_quantity_percent}
     */
    @Transactional
    public void evaluate(BotConfig bot, Forecast forecast, long intensityPercent) {
        Instant now = clock.instant();
        long botId = bot.getBotId();
        long playerId = bot.getPlayer().getId();

        /*
            1단계: 선수 락을 잡고 사전 MM 정합화로 호가를 최신으로 맞춘다
         */
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));
        if (player.getStatus() != PlayerStatus.LISTED) {
            return;
        }
        marketMakerStrategy.manageOrders(player);

        ValueBotState state = valueBotStateRepository.findById(botId).orElse(null);
        List<ValueTradingCycle> liveCycleList = valueTradingCycleRepository
                .findByBotIdAndPlayerIdAndStatusInOrderByIdAsc(botId, playerId, LIVE_CYCLE_STATUS_LIST);

        /*
            2단계: 설정 OFF·봇 OFF — 미체결 주문을 취소하고 회차를 중단한다. 새 예산은 주지 않는다
         */
        if (player.getBotIntensity() == BotIntensity.OFF) {
            cancelOrders(botId, playerId, null);
            liveCycleList.forEach(ValueTradingCycle::suspend);
            if (state == null) {
                state = ValueBotState.create(botId, playerId, forecast, now);
            }
            finish(player, state, "DISABLED", now);
            return;
        }

        // p₀·q₀가 없어 F를 만들 수 없으면 주문 판단 없이 이유만 남긴다.
        if (!forecast.ready()) {
            if (state == null) {
                state = ValueBotState.create(botId, playerId, forecast, now);
            }
            finish(player, state, "INSUFFICIENT_BASELINE", now);
            return;
        }

        /*
            3단계: 전망을 반영한다. 새 FT는 회차를 닫고, 같은 경기 정정은 주문만 다시 낸다
         */
        ForecastChange change;
        if (state == null) {
            state = ValueBotState.create(botId, playerId, forecast, now);
            change = ForecastChange.NONE;
        } else {
            change = state.applyForecast(forecast, now);
        }
        // 여기까지 왔으면 봇이 켜져 있다. OFF 때 중단했던 회차를 먼저 이어 놓고 변화에 따라 정리한다.
        liveCycleList.forEach(ValueTradingCycle::resume);
        if (change == ForecastChange.NEW_FIXTURE) {
            cancelOrders(botId, playerId, null);
            liveCycleList.forEach(cycle -> cycle.close("NEW_FORECAST", now));
        } else if (change == ForecastChange.CORRECTION) {
            cancelOrders(botId, playerId, null);
        }
        ValueTradingCycle buyCycle = openCycle(liveCycleList, true);
        ValueTradingCycle sellCycle = openCycle(liveCycleList, false);
        // 회차에 연결되지 않은 이 봇의 주문(기존 방식에서 남은 주문 등)은 정리한다.
        cancelOrphanOrders(botId, playerId, liveCycleList);

        /*
            4단계: 자기 주문을 뺀 실제 최우선 호가로 회차 종료를 먼저 처리한다
         */
        long fairValuePt = state.getFairValuePt();
        // 자기 주문을 뺀 실제 최우선 호가. 호가가 없으면 null이며, null은 "F로 복귀"로 보지 않는다.
        Long bestBidPt = orderRepository.findBestPriceExcludingMember(playerId, OrderSide.BUY.name(), botId)
                .orElse(null);
        Long bestAskPt = orderRepository.findBestPriceExcludingMember(playerId, OrderSide.SELL.name(), botId)
                .orElse(null);
        PriceBand band = orderExecutor.priceBand(player);
        int feeRateBp = orderExecutor.currentFeeRateBp();

        if (buyCycle != null && bestAskPt != null && bestAskPt >= fairValuePt) {
            cancelOrders(botId, playerId, buyCycle.getId());
            buyCycle.close("PRICE_RETURNED", now);
            buyCycle = null;
        }
        if (sellCycle != null && bestBidPt != null && bestBidPt <= fairValuePt) {
            cancelOrders(botId, playerId, sellCycle.getId());
            sellCycle.close("PRICE_RETURNED", now);
            sellCycle = null;
        }

        /*
            5단계: 새 회차를 시작한다. 전량 매도가 부분 매도보다 우선이고, 부분 매도 예약은 취소해 승계한다
         */
        String holdReason = null;
        Wallet wallet = walletRepository.findWithLockByMemberId(botId)
                .orElseThrow(() -> new IllegalStateException("wallet not found. memberId=" + botId));
        Holding holding = holdingRepository.findWithLockByMemberIdAndPlayerId(botId, playerId).orElse(null);

        ValueCycleType sellSignal = valueInvestorStrategy.sellSignal(fairValuePt, bestBidPt);
        // 전량 매도 신호는 매도 회차가 없거나 부분 매도일 때 연다. 이미 전량 매도 회차면 그대로 이어 간다.
        if (sellSignal == ValueCycleType.FULL_SELL
                && (sellCycle == null || sellCycle.getCycleType() == ValueCycleType.PARTIAL_SELL)) {
            if (sellCycle != null) {
                cancelOrders(botId, playerId, sellCycle.getId());
                sellCycle.close("SUPERSEDED", now);
            }
            long totalQuantity = totalQuantity(holding);
            sellCycle = totalQuantity > 0L
                    ? valueTradingCycleRepository.save(ValueTradingCycle.openSell(botId, playerId,
                            ValueCycleType.FULL_SELL, state.getObservedFixtureCount(), fairValuePt, totalQuantity, now))
                    : null;
        } else if (sellSignal == ValueCycleType.PARTIAL_SELL && sellCycle == null) {
            long targetQuantity = valueInvestorStrategy.partialSellTargetQuantity(totalQuantity(holding));
            if (targetQuantity > 0L) {
                sellCycle = valueTradingCycleRepository.save(ValueTradingCycle.openSell(botId, playerId,
                        ValueCycleType.PARTIAL_SELL, state.getObservedFixtureCount(), fairValuePt,
                        targetQuantity, now));
            }
        }

        boolean buySignal = valueInvestorStrategy.buySignal(fairValuePt, bestAskPt);
        long buyLimitPt = valueInvestorStrategy.cycleBuyLimitPt(fairValuePt, band.upperPt());
        // 매수 지정가가 접수 밴드 하한 아래이거나 1pt 미만이면 접수될 수 없어 회차를 열지 않는다.
        boolean buyLimitValid = buyLimitPt >= band.lowerPt() && buyLimitPt >= 1L;
        if (buySignal && buyCycle == null) {
            // 예산은 예약되지 않은 가용 현금 기준이다. 회차를 열면 이 값으로 고정된다.
            long budgetUnit = valueInvestorStrategy.cycleBuyBudgetUnit(wallet.getBalance(), intensityPercent);
            if (state.isBuyLocked()) {
                holdReason = "BUY_LOCKED";
            } else if (!buyLimitValid) {
                holdReason = "BUY_PRICE_BAND";
            } else if (valueInvestorStrategy.cycleBuyQuantity(buyLimitPt, budgetUnit, feeRateBp) == 0L) {
                holdReason = "BUY_BUDGET_TOO_SMALL";
            } else {
                buyCycle = valueTradingCycleRepository.save(ValueTradingCycle.openBuy(botId, playerId,
                        state.getObservedFixtureCount(), fairValuePt, budgetUnit, now));
            }
        }

        /*
            6단계: 열린 회차에 활성 주문이 없고 잔여분이 있으면, 시작 조건을 다시 만족할 때만 주문한다
         */
        if (buyCycle != null && buySignal && !state.isBuyLocked() && buyLimitValid
                && activeCycleOrderList(botId, playerId, buyCycle.getId()).isEmpty()) {
            long quantity = valueInvestorStrategy.cycleBuyQuantity(
                    buyLimitPt, buyCycle.remainingBudgetUnit(), feeRateBp);
            if (quantity > 0L) {
                long originalLimitPt = valueInvestorStrategy.cycleBuyLimitPt(fairValuePt, Long.MAX_VALUE);
                holdReason = submit(player, botId, OrderSide.BUY, originalLimitPt, quantity, buyCycle, holdReason);
            }
        }
        // 부분 매도 회차는 부분·전량 신호 어느 쪽이든, 전량 매도 회차는 전량 신호가 다시 있을 때만 잔여분을 낸다.
        if (sellCycle != null && sellSignal != null
                && (sellCycle.getCycleType() == ValueCycleType.PARTIAL_SELL || sellSignal == ValueCycleType.FULL_SELL)
                && activeCycleOrderList(botId, playerId, sellCycle.getId()).isEmpty()) {
            long thresholdBp = sellCycle.getCycleType() == ValueCycleType.FULL_SELL
                    ? ValueInvestorStrategy.CYCLE_FULL_SELL_THRESHOLD_BP
                    : ValueInvestorStrategy.CYCLE_PARTIAL_SELL_THRESHOLD_BP;
            long sellLimitPt = valueInvestorStrategy.cycleSellLimitPt(fairValuePt, thresholdBp, band.lowerPt());
            // 남은 목표와 지금 예약 없이 팔 수 있는 보유량 중 작은 쪽만 낸다.
            long quantity = Math.min(sellCycle.remainingTargetQuantity(),
                    holding == null ? 0L : holding.getQuantity());
            if (sellLimitPt > band.upperPt()) {
                holdReason = "SELL_PRICE_BAND";
            } else if (quantity > 0L) {
                long originalLimitPt = valueInvestorStrategy.cycleSellLimitPt(fairValuePt, thresholdBp, 1L);
                holdReason = submit(player, botId, OrderSide.SELL, originalLimitPt, quantity, sellCycle, holdReason);
            }
        }

        /*
            7단계: 사후 MM 정합화와 추적 상태 저장
         */
        finish(player, state, holdReason, now);
        log.debug("Value cycle evaluated. botId={}, playerId={}, change={}, fairValuePt={}, bestBid={}, bestAsk={}, "
                        + "buyCycleId={}, sellCycleId={}, buyLocked={}, holdReason={}",
                botId, playerId, change, fairValuePt, bestBidPt, bestAskPt,
                buyCycle == null ? null : buyCycle.getId(), sellCycle == null ? null : sellCycle.getId(),
                state.isBuyLocked(), holdReason);
    }

    /**
     * LOW 종목에서 주식이 0이 된 Value 봇을 은퇴시킨다. 남은 회차 주문을 정상 취소하고 회차를 닫는다.
     * <p>
     * <b>호출하는 곳</b> — {@code ValueInvestorStrategy.retire} ← {@code BotEngine.tick}(LOW 종목에서 재고가 소진된 봇).
     * 취소로 호가창이 바뀌므로 마지막에 MM을 다시 정합화한다.
     *
     * @param bot 은퇴시킬 Value 봇
     */
    @Transactional
    public void retire(BotConfig bot) {
        Instant now = clock.instant();
        long botId = bot.getBotId();
        long playerId = bot.getPlayer().getId();
        Player player = playerRepository.findWithLockById(playerId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PLAYER_NOT_FOUND));

        cancelOrders(botId, playerId, null);
        valueTradingCycleRepository.findByBotIdAndPlayerIdAndStatusInOrderByIdAsc(botId, playerId, LIVE_CYCLE_STATUS_LIST)
                .forEach(cycle -> cycle.close("RETIRED", now));
        bot.retire(now);
        botConfigRepository.save(bot);
        marketMakerStrategy.manageOrders(player);
    }

    /*
        PRIVATE
     */

    /** 확정 수량에 필요한 최신 반대 호가를 고르고 공유 코어로 회차 주문을 낸다. 접수 거절은 사용량을 늘리지 않고 이유만 남긴다. 호출: {@link #evaluate}. */
    private String submit(Player player, long botId, OrderSide side, long limitPt, long quantity,
                          ValueTradingCycle cycle, String holdReason) {
        /*
            1단계: 지정가가 지금 접수 범위 밖이면 주문하지 않는다.
                  수량은 기존 회차 예산·목표로 확정했다. 최신 접수 범위와 실제 반대 잔량으로 최초 지정가만 고른다
         */
        PriceBand band = orderExecutor.priceBand(player);
        if (side == OrderSide.BUY && limitPt < band.lowerPt()) {
            return "BUY_PRICE_BAND";
        }
        if (side == OrderSide.SELL && limitPt > band.upperPt()) {
            return "SELL_PRICE_BAND";
        }

        /*
            2단계: 실제 반대 호가를 읽어 이번 주문가를 고른다
         */
        long effectiveLimitPt = botOrderPriceCalculator.effectiveLimitPt(
                side, limitPt, band.lowerPt(), band.upperPt());

        OrderSide counterSide = side == OrderSide.BUY ? OrderSide.SELL : OrderSide.BUY;
        List<OrderRepository.OrderBookLevel> levels = orderRepository.findOppositePriceLevels(
                player.getId(), botId, counterSide.name(), effectiveLimitPt);

        PriceSelection selection = botOrderPriceCalculator.selectPrice(
                side, limitPt, band.lowerPt(), band.upperPt(), quantity, levels);

        log.debug("Value order price selected. botId={}, playerId={}, cycleId={}, basis={}, observedFixtureCount={}, "
                        + "originalLimitPt={}, effectiveLimitPt={}, targetQuantity={}, observedQuantity={}, "
                        + "lastRequiredPricePt={}, sufficient={}, selectedPricePt={}",
                botId, player.getId(), cycle.getId(), cycle.getCycleType(), cycle.getObservedFixtureCount(),
                selection.originalLimitPt(), selection.effectiveLimitPt(), selection.targetQuantity(),
                selection.observedQuantity(), selection.lastRequiredPricePt(), selection.sufficient(),
                selection.selectedPricePt());

        /*
            3단계: 공유 코어로 접수한다.
                  접수 거절은 사용량을 늘리지 않고 거절 코드만 보류 이유로 돌려준다
         */
        try {
            // 앞뒤 MM 갱신은 이 서비스가 직접 하므로 알림은 끄고, 주문 저장 직후·매칭 전에 회차 연결을 남긴다.
            orderService.placeOrder(botId,
                    new OrderRequest(player.getId(), side, selection.selectedPricePt(), quantity), OrderEventPolicy.SUPPRESS,
                    savedOrder -> valueTradingCycleOrderRepository.save(
                            new ValueTradingCycleOrder(savedOrder.getId(), cycle.getId())), null);
            return holdReason;
        } catch (BusinessException exception) {
            log.warn("Value cycle order rejected. botId={}, playerId={}, cycleId={}, errorCode={}",
                    botId, player.getId(), cycle.getId(), exception.getErrorCode());
            return exception.getErrorCode().name();
        }
    }

    /** 사후 MM 정합화 뒤 보류 이유를 남기고 상태를 저장한다. 호출: {@link #evaluate}(모든 종료 경로). */
    private void finish(Player player, ValueBotState state, String holdReason, Instant now) {
        marketMakerStrategy.manageOrders(player);
        state.recordHold(holdReason, now);
        valueBotStateRepository.save(state);
    }

    /**
     * 이 봇의 활성 주문을 정상 취소한다. {@code cycleId}가 있으면 그 회차 주문만, 없으면 전부 취소한다.
     * 호출: {@link #evaluate}(OFF·새 FT·정정·회차 종료·승계), {@link #retire}.
     */
    private void cancelOrders(long botId, long playerId, Long cycleId) {
        orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                        botId, playerId, ACTIVE_STATUS_LIST)
                .stream()
                .filter(order -> cycleId == null || cycleId.equals(cycleId(order)))
                .forEach(order -> orderService.cancelOrder(botId, order.getId(), OrderEventPolicy.SUPPRESS));
    }

    /**
     * 살아 있는 회차에 연결되지 않은 이 봇의 활성 주문을 정상 취소한다.
     * 실제 비교는 OPEN 회차 ID로 한다. 연결이 없는 주문(예전 {@code evaluate(ctx)} 방식에서 남은 주문)과
     * 방금 닫힌 회차의 주문이 대상이다. 호출: {@link #evaluate} 3단계.
     */
    private void cancelOrphanOrders(long botId, long playerId, List<ValueTradingCycle> liveCycleList) {
        Set<Long> openCycleIdSet = liveCycleList.stream()
                .filter(cycle -> cycle.getStatus() == ValueCycleStatus.OPEN)
                .map(ValueTradingCycle::getId)
                .collect(Collectors.toSet());
        orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                        botId, playerId, ACTIVE_STATUS_LIST)
                .stream()
                .filter(order -> !openCycleIdSet.contains(cycleId(order)))
                .forEach(order -> orderService.cancelOrder(botId, order.getId(), OrderEventPolicy.SUPPRESS));
    }

    /** 회차 하나의 활성 주문. 비어 있어야 잔여분을 새로 낸다. 호출: {@link #evaluate} 6단계. */
    private List<Order> activeCycleOrderList(long botId, long playerId, long cycleId) {
        return orderRepository.findWithLockByMemberIdAndPlayerIdAndStatusInOrderByCreatedAtAscIdAsc(
                        botId, playerId, ACTIVE_STATUS_LIST)
                .stream()
                .filter(order -> Objects.equals(cycleId(order), cycleId))
                .toList();
    }

    /** 주문이 연결된 회차 ID. 연결 행이 없으면 {@code null}. 호출: 주문을 회차별로 나누는 세 취소·조회 메서드. */
    private Long cycleId(Order order) {
        return valueTradingCycleOrderRepository.findById(order.getId())
                .map(link -> link.getCycleId()).orElse(null);
    }

    /** 열린 BUY 회차 또는 열린 매도 회차(부분·전량) 하나. 없으면 {@code null}. 중단·종료 회차는 고르지 않는다. 호출: {@link #evaluate} 3단계. */
    private ValueTradingCycle openCycle(List<ValueTradingCycle> liveCycleList, boolean buy) {
        return liveCycleList.stream()
                .filter(cycle -> cycle.getStatus() == ValueCycleStatus.OPEN)
                .filter(cycle -> (cycle.getCycleType() == ValueCycleType.BUY) == buy)
                .findFirst()
                .orElse(null);
    }

    /** 예약 포함 총보유량. 보유 행이 없으면 0이다. 매도 회차 목표를 정할 때 쓴다. 호출: {@link #evaluate} 5단계. */
    private long totalQuantity(Holding holding) {
        return holding == null ? 0L : Math.addExact(holding.getQuantity(), holding.getLockedQuantity());
    }

    /** 스탯 행을 관측으로 바꾼다. S는 배당 정산과 같은 계산기로 구한다. 호출: {@link #loadForecasts}. */
    private Observation toObservation(ForecastObservationRow row) {
        long statScoreMilli = statScoreCalculator.calculateMilli(new Stat(
                row.getMinutes(), row.getGoals(), row.getAssists(), row.getRatingMilli(), row.getRedCards()))
                .totalMilli();
        return new Observation(row.getFixtureId(), row.getKickoffAt(), row.getMinutes(), statScoreMilli);
    }

    /*
        DTO
     */

    /** 같은 전망을 공유하는 선수·αp·αq 조합. {@link #loadForecasts}에서 같은 계산을 두 번 하지 않도록 Map 키로 쓴다. */
    private record ForecastKey(long playerId, int alphaPBp, int alphaQBp) {
    }
}
