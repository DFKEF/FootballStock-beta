package com.dfkef.footballstock.bot.engine;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.AssetSnapshot;
import com.dfkef.footballstock.bot.dto.BotSnapshotData.TickSnapshot;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.repository.MarketMakerStateRepository;
import com.dfkef.footballstock.bot.service.ValueTradingCycleService;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import com.dfkef.footballstock.bot.strategy.BotStrategy;
import com.dfkef.footballstock.bot.strategy.MarketMakerStrategy;
import com.dfkef.footballstock.bot.strategy.MomentumStrategy;
import com.dfkef.footballstock.bot.strategy.PanicStrategy;
import com.dfkef.footballstock.bot.strategy.ValueInvestorStrategy;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.service.OrderService;
import com.dfkef.footballstock.player.domain.BotIntensity;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 봇 엔진 — §7.1b 스레드 모델을 따른다.
 * <p>
 * {@code @Scheduled}(관리형 스레드 풀) 하나가 봇을 "순차 순회"한다 — 봇마다
 * 별도 스레드를 띄우거나 {@code sleep}하지 않는다. 반응 지연은 스레드가 아니라
 * {@link BotContextFactory}의 데이터 필터로 구현한다 (D31).
 * <p>
 * 지속 주문을 관리하는 MM·VALUE도 {@link BotStrategy} 진입점으로 실행한다.
 * 두 전략의 주문은 틱마다 전부 취소하지 않는다.
 * <p>
 * 주문 위생 규칙: cancel-replace 방식(<b>취소가 항상 먼저</b>, {@link #tick()} 참조),
 * TTL 60초, 선수·방향별 활성 주문은 3건 이하로 유지한다 — 지키지 않으면 예약
 * 자산이 무한히 잠긴다.
 * <p>
 * <b>호출하는 곳</b> — Spring 스케줄러만 {@link #tick()}을 부른다(기동 3초 뒤부터, 이전 틱이 끝나고 5초마다).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BotEngine {

    /** 전역 엔진 틱 주기(ms). 5초마다 활성 봇을 전부 순회한다. */
    private static final long TICK_MILLIS = 5_000L;

    /** 틱 위상을 어긋나게 두는 고정 오프셋(ms). 무작위 지터는 리플레이 결정론을 깨므로 쓰지 않는다. */
    private static final long TICK_PHASE_OFFSET_MILLIS = 3_000L;

    /** LOW 틱 샘플링 주기 설정 키 — 이 값으로 나눠떨어지는 틱에서만 평가한다 (D10). */
    private static final String LOW_TICK_DIVISOR = "bot_low_tick_divisor";

    /** LOW 주문 수량 배율(%) 설정 키 — HIGH 수량을 이 비율로 줄인다 (D10). */
    private static final String LOW_QUANTITY_PERCENT = "bot_low_quantity_percent";

    /** HIGH 종목의 수량 배율(%) — 줄이지 않는다. */
    private static final long HIGH_QUANTITY_PERCENT = 100L;

    private final BotConfigRepository botConfigRepository;
    private final BotContextFactory botContextFactory;
    private final OrderService orderService;
    private final MarketConfigService marketConfigService;
    private final ValueInvestorStrategy valueInvestorStrategy;
    private final MomentumStrategy momentumStrategy;
    private final PanicStrategy panicStrategy;
    private final MarketMakerStrategy marketMakerStrategy;
    private final MarketMakerStateRepository marketMakerStateRepository;
    private final ValueTradingCycleService valueTradingCycleService;
    private final Clock clock;

    /** 순회 시작점 회전에만 쓰는 유일한 가변 상태 — 매 틱 한 칸씩 결정론적으로 옮긴다. */
    private long tickIndex = 0L;

    /**
     * 활성 봇을 한 바퀴 순회하며 각자 주문을 재평가한다.
     * <p>
     * {@code @Scheduled(fixedDelay = ...)} + {@code @EnableScheduling}으로 등록하고,
     * 틱 위상을 고정 오프셋으로 어긋나게 둔다 (D31). 절차:
     * <pre>{@code
     * sharedSnapshot = botContextFactory.loadTickSnapshot(activeBots);
     * for (bot : activeBots) {           // bot_intensity=OFF 선수는 스킵 (D10)
     *     // ① 취소가 먼저다 — 순서가 뒤집히면 호가가 깜빡인다 (아래 설명)
     *     이 봇·이 선수의 활성 주문 전부 cancel → 예약 자산 해제
     *     // ② 취소 후 가용 자산과 같은 총자산이 담긴 공통 스냅샷에서 컨텍스트를 만든다
     *     ctx = botContextFactory.create(bot, sharedSnapshot);
     *     intents = bot.strategy.evaluate(ctx);
     *     // ③ 유저와 같은 경로를 탄다 (D9)
     *     orderService.placeOrder(bot.memberId, ...);
     * }
     * }</pre>
     * <b>cancel이 evaluate보다 먼저여야 하는 이유</b> — 수량 클램프(D44)가 가용
     * 자산(예약 제외)을 기준으로 계산하기 때문이다. 취소를 나중에 하면 직전 틱의
     * 자기 주문이 자산을 잡고 있어 이번 틱은 수량 0으로 계산되고, 그 뒤 취소가
     * 일어나 호가가 사라진다. 다음 틱엔 자산이 풀려 다시 주문이 나가므로
     * <b>호가가 틱마다 나타났다 사라지는 진동</b>이 생긴다. "cancel-replace"라는
     * 이름 그대로 취소가 앞이다.
     */
    @Scheduled(initialDelay = TICK_PHASE_OFFSET_MILLIS, fixedDelay = TICK_MILLIS)
    public void tick() {
        /*
            1단계: 활성 봇을 조회하고 공유 스냅샷을 준비한다.
                  활성 봇이 비어 있어도 스냅샷은 항상 읽는다. 가격 이력 리셋을 담당하기 때문이다
         */
        List<BotConfig> activeBots = botConfigRepository.findAllByStatusOrderByBotIdAsc(BotLifecycleStatus.ACTIVE);
        TickSnapshot sharedSnapshot = botContextFactory.loadTickSnapshot(activeBots);
        if (activeBots.isEmpty()) {
            return;
        }

        /*
            2단계: 순회 시작점을 회전한다.
                  매 틱 같은 봇이 먼저 주문하면 가격 우선순위를 독점하므로 시작점만 한 칸씩 옮긴다.
                  무작위 셔플은 리플레이 결정론을 깨므로 쓰지 않는다
         */
        int n = activeBots.size();
        int start = Math.floorMod(tickIndex, n);
        long currentTick = tickIndex;
        tickIndex++;

        /*
            3단계: LOW 정책값을 이번 틱에 한 번만 읽는다.
                  LOW 종목이 하나도 없으면 설정을 읽지 않는다
         */
        boolean hasLowIntensityBot = activeBots.stream()
                .anyMatch(bot -> bot.getPlayer().getBotIntensity() == BotIntensity.LOW);
        long lowTickDivisor = hasLowIntensityBot ? marketConfigService.getLong(LOW_TICK_DIVISOR) : 1L;
        long lowQuantityPercent =
                hasLowIntensityBot ? marketConfigService.getLong(LOW_QUANTITY_PERCENT) : HIGH_QUANTITY_PERCENT;

        /*
            3-1단계: 지속 주문 상태를 이번 틱에 한 번 확인한다.
                  MM 호가와 VALUE 회차 주문은 틱마다 전부 취소하지 않는다
         */
        // 수량 기반 MM 상태가 있는 종목 ID. 이 종목의 MM 봇은 지속 호가 흐름을 탄다.
        Set<Long> ladderPlayerIdSet = marketMakerStateRepository.findAllById(activeBots.stream()
                        .map(bot -> bot.getPlayer().getId()).distinct().toList())
                .stream()
                .map(state -> state.getPlayerId())
                .collect(Collectors.toSet());
        Map<Long, Forecast> valueForecastMap = valueTradingCycleService.loadForecasts(activeBots);

        /*
            4단계: 봇마다 취소, 은퇴 판정, 컨텍스트 생성, 평가, 제출 순서로 한 바퀴 순회한다.
         */
        for (int i = 0; i < n; i++) {
            BotConfig bot = activeBots.get((start + i) % n);
            BotIntensity intensity = bot.getPlayer().getBotIntensity();

            Forecast valueForecast = valueForecastMap.get(bot.getBotId());
            boolean hasLadderState = ladderPlayerIdSet.contains(bot.getPlayer().getId());
            // MM 상태도 Value 전망도 없는 OFF 봇은 전략을 풀 필요 없이 여기서 취소하고 넘긴다. 나머지 OFF는 아래 흐름이 처리한다.
            if (intensity == BotIntensity.OFF && !hasLadderState && valueForecast == null) {
                orderService.cancelActiveOrders(bot.getBotId(), bot.getPlayer().getId());
                continue;
            }

            BotStrategy strategy = resolveStrategy(bot);
            if (strategy.managesOrders(hasLadderState, valueForecast)) {
                try {
                    // MM 지속 호가는 LOW 정책을 적용하지 않는다. Value 회차는 기존 LOW 정책을 유지한다.
                    if (valueForecast != null && intensity == BotIntensity.LOW && isDrained(bot, sharedSnapshot)) {
                        strategy.retire(bot);
                        log.info("bot retired. botId={} playerId={}", bot.getBotId(), bot.getPlayer().getId());
                        continue;
                    }
                    if (valueForecast != null && intensity == BotIntensity.LOW
                            && !isSampledTick(bot, currentTick, lowTickDivisor)) {
                        continue;
                    }
                    strategy.manageOrders(bot, valueForecast,
                            intensity == BotIntensity.LOW ? lowQuantityPercent : HIGH_QUANTITY_PERCENT);
                } catch (RuntimeException exception) {
                    log.warn("managed bot tick failed. botId={} playerId={}",
                            bot.getBotId(), bot.getPlayer().getId(), exception);
                }
                continue;
            }

            /*
                취소가 먼저다 — 순서가 뒤집히면 호가가 깜빡인다.
                취소가 실패하면 이 봇만 이번 틱을 건너뛴다. 예약이 남은 자산으로 평가하면
                수량이 틀어지고, 다른 봇의 순회까지 멈출 이유는 없다
             */
            try {
                orderService.cancelActiveOrders(bot.getBotId(), bot.getPlayer().getId());
            } catch (RuntimeException exception) {
                log.warn("bot cancel failed. botId={} playerId={}",
                        bot.getBotId(), bot.getPlayer().getId(), exception);
                continue;
            }

            // OFF 종목은 취소만 하고 평가하지 않는다.
            if (intensity == BotIntensity.OFF) {
                continue;
            }

            /*
                은퇴 판정은 LOW에서만 한다 (D43 / S17).
                취소로 예약을 푼 뒤라야 재고가 진짜 0인지 볼 수 있고,
                HIGH의 재고 0은 은퇴가 아니라 기존 현금으로 매수를 재개할 상태다
             */
            if (intensity == BotIntensity.LOW && isDrained(bot, sharedSnapshot)) {
                bot.retire(clock.instant());
                botConfigRepository.save(bot);
                log.info("bot retired. botId={} playerId={}", bot.getBotId(), bot.getPlayer().getId());
                continue;
            }

            // LOW는 결정론적으로 고른 틱에서만 평가한다 — 무작위 샘플링은 리플레이 재현을 깬다 (D31).
            if (intensity == BotIntensity.LOW && !isSampledTick(bot, currentTick, lowTickDivisor)) {
                continue;
            }

            /*
                전략 해석 실패는 격리하지 않는다 — 설정이 잘못된 것이라 조용히 넘기면
                그 봇이 영영 돌지 않는 것을 아무도 모른다
             */
            long quantityPercent =
                    intensity == BotIntensity.LOW ? lowQuantityPercent : HIGH_QUANTITY_PERCENT;

            /*
                평가와 제출은 봇 단위로 격리한다 — 한 봇의 실패가 남은 봇의 순회를 멈추지 않는다
             */
            try {
                // 취소 후 가용 자산과 같은 총자산이 담긴 공통 스냅샷에서 컨텍스트를 만든다.
                BotContext ctx = botContextFactory.create(bot, sharedSnapshot);

                // 담당 전략으로 이번 틱의 주문 의도를 계산한다.
                List<OrderIntent> intents = strategy.evaluate(ctx);

                /*
                    유저와 같은 경로를 탄다. 한 봇의 거절이 순회를 멈추지 않도록 여기서 잡고,
                    거절을 조용히 삼키지 않게 구조화 로그를 남긴다
                 */
                for (OrderIntent intent : intents) {
                    // LOW는 같은 의도라도 수량을 줄여 낸다.
                    long quantity = Math.floorDiv(
                            Math.multiplyExact(intent.quantity(), quantityPercent), HIGH_QUANTITY_PERCENT);

                    if (quantity <= 0L) {
                        continue;
                    }

                    try {
                        OrderRequest request = new OrderRequest(
                                intent.playerId(), intent.side(), intent.price(), quantity);
                        if ("MM".equals(bot.getStrategy())) {
                            orderService.placePostOnlyOrder(bot.getBotId(), request);
                        } else {
                            orderService.placeOrder(bot.getBotId(), request);
                        }
                    } catch (BusinessException exception) {
                        log.warn("bot order rejected. botId={} playerId={} errorCode={}",
                                bot.getBotId(), intent.playerId(), exception.getErrorCode());
                    }
                }
            } catch (RuntimeException exception) {
                log.warn("bot tick failed. botId={} playerId={}",
                        bot.getBotId(), bot.getPlayer().getId(), exception);
            }
        }
    }

    /**
     * 취소를 마친 봇의 재고가 완전히 비었는지 본다.
     *
     * @param botConfig 판정할 봇
     * @param snapshot 이번 틱의 공유 스냅샷 — 재고는 {@code quantity + lockedQuantity} 합계다
     * @return 재고가 0이면 참
     */
    private boolean isDrained(BotConfig botConfig, TickSnapshot snapshot) {
        AssetSnapshot asset = snapshot.assetMap().get(botConfig.getBotId());

        return asset != null && asset.quantity() == 0L;
    }

    /**
     * LOW 종목의 봇이 이번 틱에 평가 대상인지 결정론적으로 고른다.
     * <p>
     * 봇 id를 함께 섞어 같은 틱에 모든 LOW 봇이 한꺼번에 깨어나지 않게 한다.
     *
     * @param botConfig 판정할 봇
     * @param currentTick 이번 틱 번호
     * @param lowTickDivisor 몇 틱에 한 번 평가할지
     * @return 평가 대상이면 참
     */
    private boolean isSampledTick(BotConfig botConfig, long currentTick, long lowTickDivisor) {
        if (lowTickDivisor <= 1L) {
            return true;
        }

        return Math.floorMod(botConfig.getBotId() + currentTick, lowTickDivisor) == 0L;
    }

    /**
     * {@code bot_config.strategy} 문자열로 이번 틱에 실행할 전략 구현체를 고른다.
     *
     * @param botConfig 전략을 고를 봇 설정
     * @return 해당 전략 구현체
     */
    private BotStrategy resolveStrategy(BotConfig botConfig) {
        return switch (botConfig.getStrategy()) {
            case "VALUE" -> valueInvestorStrategy;
            case "MOMENTUM" -> momentumStrategy;
            case "PANIC" -> panicStrategy;
            case "MM" -> marketMakerStrategy;
            default -> throw new IllegalStateException(
                    "Unknown bot strategy: " + botConfig.getStrategy() + ". botId=" + botConfig.getBotId());
        };
    }
}
