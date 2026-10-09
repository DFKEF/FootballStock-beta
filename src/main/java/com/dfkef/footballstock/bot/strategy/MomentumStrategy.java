package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.domain.BotOrderSignalStatus;

import com.dfkef.footballstock.bot.domain.BotDecisionReason;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.bot.dto.BotDecisionData.SignalSnapshot;
import com.dfkef.footballstock.bot.dto.MomentumData.Basis;
import com.dfkef.footballstock.bot.dto.MomentumData.Candle;
import com.dfkef.footballstock.bot.dto.MomentumData.Input;
import com.dfkef.footballstock.bot.dto.MomentumData.Pivot;
import com.dfkef.footballstock.bot.dto.MomentumData.State;
import com.dfkef.footballstock.bot.dto.MomentumData.TradePrice;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * 실제 닫힌 봉의 마지막 네 굴곡을 추종하고, 실제 체결 이탈 때 주문 잔량을 취소한다.
 * <p>
 * <b>판단 규칙</b> (BOT-DESIGN §2.2, FORMULAS §6.5)
 * <ul>
 *   <li>굴곡 네 개가 저점 → 고점 → 더 높은 저점 → 더 높은 고점이면 BUY, 그 반대면 SELL. 세 번째 굴곡이 유지 경계다.</li>
 *   <li>주문가는 최근 체결가의 103%(BUY)·97%(SELL), 규모는 가용 현금·가용 주식의 8%다.</li>
 *   <li>체결가가 경계를 넘어가면(동가는 유지) 판단이 끝나고 잔량을 취소한다. 가격이 돌아와도 되살리지 않는다.</li>
 *   <li>한 구조는 한 번만 쓴다. 활성 주문이 있으면 같은 방향 새 구조는 경계만 강화한다.</li>
 * </ul>
 * DB를 읽지 않는 순수 판단이다. 입력은 {@code BotContextFactory.momentumInput}이, 저장은 {@code BotDecisionService}가, 접수는 {@code BotOrderService}가 맡는다.
 * <b>호출하는 곳</b> — {@code BotOrderService.evaluateBotDecision}, {@code BotOrderService.submitBotSignal}(접수 직전 재검증).
 */
@Component
public class MomentumStrategy implements BotStrategy {
    /** 추격 가격 오프셋 300bp = 3%. BUY는 최근 체결가 +3%, SELL은 −3%. */
    private static final long CHASE_PRICE_OFFSET_BP = 300L;
    /** 신규 주문 규모 800bp = 가용 자산의 8%. */
    private static final long SIZE_BP = 800L;
    /** 새 판단에 필요한 최소 실제 봉 수. 이보다 적으면 굴곡을 믿지 않는다. */
    private static final int MIN_ACTUAL_CANDLES = 9;

    /**
     * 저장된 상태·근거와 새 봉·체결로 이번 판단을 만든다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>저장 상태를 지역 변수로 풀고, 이미 쓴 근거 중 가장 늦은 굴곡 시각을 찾는다.</li>
     *   <li>원래 근거 범위의 봉이 정정됐으면 근거를 무효화한다({@code BASIS_CORRECTED}).</li>
     *   <li>지난 검사 이후 체결을 시간순으로 보며 경계 첫 이탈을 찾는다({@code BOUNDARY_CROSSED}). 검사 위치는 끝까지 옮긴다.</li>
     *   <li>무효 사유가 있으면 활성 근거를 모두 무효화하고 방향·경계를 비운다.</li>
     *   <li>새 관찰 범위의 닫힌 봉으로 굴곡을 정리해 방향을 정한다.</li>
     *   <li>신규 판단이 허용되고 처음 보는 구조면: 같은 방향 활성 주문이 있으면 경계만 강화, 없으면 반대 잔량을 취소하고 새 의도를 고정한다.
     *       주문하지 못하면 SKIPPED로 기회만 소비한다.</li>
     * </ol>
     *
     * @param ctx {@code momentumInput}이 채워진 컨텍스트. 가용 자산은 예약분을 뺀 값이다
     * @return 새 주문·취소할 주문·저장할 상태·근거 변경. 관측은 없다
     */
    @Override
    public Decision evaluate(BotContext ctx) {
        /*
            1단계: 저장 상태를 지역 변수로 푼다.
                  처음 판단하는 봇이면 저장 상태가 없어 모두 빈 값으로 시작한다
         */
        Input input = Objects.requireNonNull(ctx.momentumInput(), "momentumInput");
        State previous = input.state();

        OrderSide direction = previous == null ? null : previous.direction();
        long boundaryPt = previous == null ? 0L : previous.boundaryPt();
        Long appliedTradeId = previous == null ? null : previous.boundaryAppliedTradeId();
        Instant appliedAt = previous == null ? null : previous.boundaryAppliedAt();
        Long checkedTradeId = previous == null ? null : previous.lastCheckedTradeId();
        Instant invalidatedAt = previous == null ? null : previous.invalidatedAt();
        String lastSignalKey = previous == null ? null : previous.lastSignalKey();
        Basis basis = previous == null ? null : previous.basis();

        /*
            2단계: 이미 쓴 구조들의 마지막 굴곡 중 가장 늦은 시각을 찾는다.
                  새 구조는 이보다 뒤의 굴곡으로 끝나야 새 기회다
         */
        Instant latestConsumedPivot = basis == null || basis.pivots().isEmpty()
                ? null
                : basis.pivots().getLast().bucketStart();

        for (SignalSnapshot snapshot : input.signals()) {
            Basis consumed = snapshot.signal().momentumBasis();
            if (consumed != null && !consumed.pivots().isEmpty()) {
                Instant lastPivot = consumed.pivots().getLast().bucketStart();
                if (latestConsumedPivot == null || lastPivot.isAfter(latestConsumedPivot)) {
                    latestConsumedPivot = lastPivot;
                }
            }
        }

        List<Long> cancelOrderIds = new ArrayList<>();
        List<Signal> signals = new ArrayList<>();
        List<OrderIntent> orderIntents = new ArrayList<>();

        /*
            3단계: 원래 근거 범위의 봉이 정정됐으면 근거를 무효화한다.
                  기존 근거의 정정을 완전히 재구성된 실제 봉에서 검증한다. 캐시 누락은 무효 사유가 아니다
         */
        BotDecisionReason invalidReason = null;

        if (direction != null && basis != null && !input.retainedBasisCandles().isEmpty()
                && !basisStillValid(basis, input.retainedBasisCandles())) {
            invalidReason = BotDecisionReason.BASIS_CORRECTED;
            invalidatedAt = input.now();
        }

        for (SignalSnapshot snapshot : input.signals()) {
            Basis original = snapshot.signal().momentumBasis();
            if (snapshot.active() && original != null && !input.retainedBasisCandles().isEmpty()
                    && !basisStillValid(original, input.retainedBasisCandles())) {
                invalidate(snapshot, BotDecisionReason.BASIS_CORRECTED, cancelOrderIds, signals);
                invalidReason = BotDecisionReason.BASIS_CORRECTED;
                invalidatedAt = input.now();
            }
        }

        /*
            4단계: 지난 확인 이후의 모든 실제 체결을 시간·ID 순으로 검사하여 첫 이탈을 기억한다
         */
        List<TradePrice> trades = input.trades().stream()
                .sorted(Comparator.comparing(TradePrice::executedAt).thenComparingLong(TradePrice::id))
                .toList();

        for (TradePrice trade : trades) {
            if (checkedTradeId != null && trade.id() <= checkedTradeId) {
                continue;
            }

            // 경계를 적용한 뒤의 체결인지 — 적용 직전 체결 ID가 있으면 ID로, 없으면 적용 시각으로 가른다.
            boolean afterBoundary = appliedTradeId != null
                    ? trade.id() > appliedTradeId
                    : appliedAt == null || trade.executedAt().isAfter(appliedAt);

            if (invalidReason == null && direction != null && afterBoundary
                    && outside(direction, trade.pricePt(), boundaryPt)) {
                invalidReason = BotDecisionReason.BOUNDARY_CROSSED;
                invalidatedAt = trade.executedAt();
            }
        }

        /*
            5단계: 이탈을 찾았어도 검사 위치는 이번에 읽은 마지막 체결까지 옮긴다.
                  다음 판단이 같은 체결을 다시 보지 않게 한다
         */
        for (TradePrice trade : trades) {
            checkedTradeId = checkedTradeId == null ? trade.id() : Math.max(checkedTradeId, trade.id());
        }

        if (input.latestTrade() != null) {
            checkedTradeId = checkedTradeId == null
                    ? input.latestTrade().id()
                    : Math.max(checkedTradeId, input.latestTrade().id());
        }

        /*
            6단계: 무효 사유가 있으면 활성 근거를 모두 무효화하고 방향·경계를 비운다
         */
        if (invalidReason != null) {
            for (SignalSnapshot snapshot : input.signals()) {
                if (snapshot.active()) {
                    invalidate(snapshot, invalidReason, cancelOrderIds, signals);
                }
            }

            direction = null;
            boundaryPt = 0L;
            basis = null;
            appliedTradeId = null;
            appliedAt = null;
        }

        /*
            7단계: 신규 관찰 범위 안의 실제 닫힌 봉만 사용해 strict 굴곡을 정규화하고 방향을 정한다.
                  가장 최근 굴곡 네 개가 부족하면 빈 목록이라 방향이 나오지 않는다
         */
        List<Candle> candles = closedCandles(input.candles(), input.windowStart(), input.windowEnd(), input.interval());
        List<Pivot> pivots = normalizedPivots(candles);
        List<Pivot> lastFour = pivots.size() < 4 ? List.of() : pivots.subList(pivots.size() - 4, pivots.size());
        OrderSide newDirection = directionOf(lastFour);

        // 이번 판단의 상태 사유. 무효 사유가 있으면 그것이 우선이다.
        BotDecisionReason reason = candles.size() < MIN_ACTUAL_CANDLES ? BotDecisionReason.INSUFFICIENT_CANDLES
                : pivots.size() < 4 ? BotDecisionReason.INSUFFICIENT_PIVOTS
                : newDirection == null ? BotDecisionReason.NO_DIRECTION
                : BotDecisionReason.VALID;
        if (invalidReason != null) {
            reason = invalidReason;
        }

        /*
            8단계: 새 굴곡 기회를 한 번만 소비한다.
                  비참여 틱에도 앞선 무효화와 체결 검사는 유지한다
         */
        if (candles.size() >= MIN_ACTUAL_CANDLES && newDirection != null && input.allowNewOrders()) {
            // 이미 쓴 구조인지 본다.
            String key = signalKey(input.interval(), lastFour);
            boolean alreadyConsumed = key.equals(lastSignalKey)
                    || input.signals().stream().anyMatch(snapshot -> key.equals(snapshot.signal().key()));

            // 새 기회 조건 — 마지막 굴곡이 마지막 이탈보다도, 이미 쓴 구조의 마지막 굴곡보다도 뒤여야 한다(봉 정정은 새 기회가 아니다).
            Instant lastPivotAt = lastFour.getLast().bucketStart();
            boolean hasFreshPivot = (invalidatedAt == null || lastPivotAt.isAfter(invalidatedAt))
                    && (latestConsumedPivot == null || lastPivotAt.isAfter(latestConsumedPivot));

            if (!alreadyConsumed && hasFreshPivot) {
                /*
                    8-1단계: 이번 구조를 근거로 잡고 새 경계를 정한다.
                            세 번째 굴곡(BUY는 더 높은 저점, SELL은 더 낮은 고점)이 유지 경계다
                 */
                lastSignalKey = key;
                Basis newBasis = new Basis(input.windowStart(), input.windowEnd(), input.interval(), lastFour);
                long newBoundaryPt = lastFour.get(2).closePt();

                // 최근 체결이 없거나 이미 경계 밖이면 주문하지 않고 기회만 소비한다.
                TradePrice latest = input.latestTrade();
                BotDecisionReason skippedReason = latest == null ? BotDecisionReason.NO_ACTUAL_TRADE
                        : outside(newDirection, latest.pricePt(), newBoundaryPt) ? BotDecisionReason.CURRENT_OUTSIDE_BOUNDARY
                        : null;

                // 지금 살아 있는 근거 — 위에서 이번에 무효화한 것은 뺀다.
                List<SignalSnapshot> active = input.signals().stream()
                        .filter(SignalSnapshot::active)
                        .filter(snapshot -> signals.stream().noneMatch(update -> update.key().equals(snapshot.signal().key())
                                && update.status() == BotOrderSignalStatus.INVALIDATED))
                        .toList();

                /*
                    8-2단계: 같은 방향 잔량이 남으면 경계만 강화하고 추가 주문 기회를 남기지 않는다
                 */
                boolean sameDirectionActive = active.stream()
                        .anyMatch(snapshot -> snapshot.signal().intent() != null
                                && snapshot.signal().intent().side() == newDirection);

                if (skippedReason == null && sameDirectionActive) {
                    // 강화 = BUY는 경계가 올라갈 때, SELL은 내려갈 때만. 느슨해지는 경계는 받지 않는다.
                    boolean tightens = direction == null || newDirection != direction
                            || (newDirection == OrderSide.BUY ? newBoundaryPt > boundaryPt : newBoundaryPt < boundaryPt);

                    if (tightens) {
                        direction = newDirection;
                        boundaryPt = newBoundaryPt;
                        appliedTradeId = latest.id();
                        appliedAt = input.now();
                        basis = newBasis;
                    }

                    skippedReason = BotDecisionReason.ACTIVE_ORDER;
                }

                /*
                    8-3단계: 반대 방향 잔량을 먼저 취소하고 이번 구조로 고정한 주문을 만든다
                 */
                if (skippedReason == null) {
                    for (SignalSnapshot snapshot : active) {
                        invalidate(snapshot, BotDecisionReason.OPPOSITE_STRUCTURE, cancelOrderIds, signals);
                    }

                    direction = newDirection;
                    boundaryPt = newBoundaryPt;
                    appliedTradeId = latest.id();
                    appliedAt = input.now();
                    basis = newBasis;

                    // 추격가 = 최근 체결가의 103%(BUY)·97%(SELL) 내림.
                    long offsetBp = newDirection == OrderSide.BUY ? CHASE_PRICE_OFFSET_BP : -CHASE_PRICE_OFFSET_BP;
                    long chasePricePt = Math.floorDiv(Math.multiplyExact(latest.pricePt(), BP_DENOMINATOR + offsetBp), BP_DENOMINATOR);

                    if (ctx.availableBalanceUnit() < 0 || ctx.availableQuantity() < 0 || ctx.feeRateBp() < 0) {
                        throw new IllegalArgumentException("available assets and feeRateBp must be nonnegative");
                    }

                    // 매수 예산 = 가용 현금의 8% 내림. 매도는 예산이 없다.
                    long budgetUnit = newDirection == OrderSide.BUY
                            ? Math.floorDiv(Math.multiplyExact(ctx.availableBalanceUnit(), SIZE_BP), BP_DENOMINATOR)
                            : 0L;

                    // 결과는 버리고 pt → unit 환산의 오버플로만 검사한다.
                    Math.multiplyExact(chasePricePt, Money.UNIT_PER_PT);
                    long priceUnit = Money.ptToUnit(chasePricePt);

                    // BUY: 예산 ÷ (1주 가격 × (1 + 수수료율)) 내림. SELL: 가용 주식의 8% 내림.
                    long quantity = newDirection == OrderSide.BUY
                            ? Math.floorDiv(Math.multiplyExact(budgetUnit, BP_DENOMINATOR),
                                    Math.multiplyExact(priceUnit, BP_DENOMINATOR + ctx.feeRateBp()))
                            : Math.floorDiv(Math.multiplyExact(ctx.availableQuantity(), SIZE_BP), BP_DENOMINATOR);

                    if (quantity > 0) {
                        if (newDirection == OrderSide.BUY) {
                            long costUnit = Math.multiplyExact(priceUnit, quantity);

                            // 결과는 버리고 수수료 계산의 오버플로만 검사한다. 아래에서 올림 수수료까지 예산 안인지 확인한다.
                            Math.multiplyExact(costUnit, ctx.feeRateBp());
                            long spentUnit = Math.addExact(costUnit, Money.feeCeilUnit(costUnit, ctx.feeRateBp()));
                            if (spentUnit > budgetUnit) {
                                throw new IllegalStateException("momentum order exceeds fixed budget");
                            }
                        }

                        OrderIntent intent = new OrderIntent(ctx.playerId(), newDirection, chasePricePt, quantity);
                        orderIntents.add(intent);
                        signals.add(new Signal(key, intent, budgetUnit, newBasis, null, BotOrderSignalStatus.PENDING, null));
                    } else {
                        skippedReason = BotDecisionReason.ZERO_ASSETS;
                    }
                }

                /*
                    8-4단계: 주문하지 못한 기회는 SKIPPED로 남겨 같은 구조를 다시 쓰지 않게 한다
                 */
                if (skippedReason != null) {
                    signals.add(new Signal(key, null, 0L, newBasis, null, BotOrderSignalStatus.SKIPPED, skippedReason));
                }
            }
        }

        /*
            9단계: 다음 판단에 이어 쓸 상태와 이번 판단 결과를 돌려준다
         */
        State state = new State(direction, boundaryPt, appliedTradeId, appliedAt, checkedTradeId,
                invalidatedAt, lastSignalKey, basis, reason);

        return new Decision(orderIntents, cancelOrderIds, state, null, signals, List.of());
    }

    /** 체결가가 경계를 넘어갔는지. BUY는 경계보다 낮으면, SELL은 높으면 이탈이다. 동가는 이탈이 아니다. */
    private static boolean outside(OrderSide direction, long pricePt, long boundaryPt) {
        return direction == OrderSide.BUY ? pricePt < boundaryPt : pricePt > boundaryPt;
    }

    /** [start, end) 안에서 시작했고 end까지 완전히 닫힌 봉만 시간순으로 남긴다. 진행 중인 봉은 빠진다. */
    private static List<Candle> closedCandles(List<Candle> candles, Instant start, Instant end, CandleInterval interval) {
        return candles.stream()
                .filter(candle -> !candle.bucketStart().isBefore(start)
                        && candle.bucketStart().isBefore(end)
                        && !candle.bucketStart().plus(interval.length()).isAfter(end))
                .sorted(Comparator.comparing(Candle::bucketStart))
                .toList();
    }

    /** 앞뒤 실제 봉 두 개씩보다 엄격한 후보만 남기고, 연속 같은 종류는 더 극단적인 후보를 유지한다. */
    private static List<Pivot> normalizedPivots(List<Candle> candles) {
        List<Pivot> pivots = new ArrayList<>();

        for (int i = 2; i < candles.size() - 2; i++) {
            // 앞뒤 두 봉씩보다 모두 높으면 고점, 모두 낮으면 저점 후보다.
            Candle candle = candles.get(i);
            boolean high = true;
            boolean low = true;
            for (int offset : new int[] {-2, -1, 1, 2}) {
                high &= candle.closePt() > candles.get(i + offset).closePt();
                low &= candle.closePt() < candles.get(i + offset).closePt();
            }

            if (!high && !low) {
                continue;
            }

            // 직전 굴곡과 같은 종류면 더 극단적인 쪽만 남기고, 다른 종류면 새로 붙인다.
            Pivot candidate = new Pivot(candle.bucketStart(), candle.closePt(), high);
            if (!pivots.isEmpty() && pivots.getLast().high() == high) {
                Pivot previous = pivots.getLast();
                boolean moreExtreme = high ? candidate.closePt() > previous.closePt() : candidate.closePt() < previous.closePt();
                if (moreExtreme) {
                    pivots.set(pivots.size() - 1, candidate);
                }
            } else {
                pivots.add(candidate);
            }
        }

        return pivots;
    }

    /** 굴곡 네 개의 방향. 저→고→더 높은 저→더 높은 고면 BUY, 고→저→더 낮은 고→더 낮은 저면 SELL, 아니면 {@code null}. */
    private static OrderSide directionOf(List<Pivot> pivots) {
        if (pivots.size() != 4) {
            return null;
        }

        Pivot first = pivots.get(0);
        Pivot second = pivots.get(1);
        Pivot third = pivots.get(2);
        Pivot fourth = pivots.get(3);

        // 저 → 고 → 더 높은 저 → 더 높은 고
        if (!first.high() && second.high() && !third.high() && fourth.high()
                && third.closePt() > first.closePt() && fourth.closePt() > second.closePt()) {
            return OrderSide.BUY;
        }

        // 고 → 저 → 더 낮은 고 → 더 낮은 저
        if (first.high() && !second.high() && third.high() && !fourth.high()
                && third.closePt() < first.closePt() && fourth.closePt() < second.closePt()) {
            return OrderSide.SELL;
        }

        return null;
    }

    /** 구조의 근거 키 = {@code MOMENTUM:봉간격:굴곡시각1:…:굴곡시각4}. 같은 굴곡 구조면 같은 키라 두 번 쓰지 않는다. */
    private static String signalKey(CandleInterval interval, List<Pivot> pivots) {
        StringBuilder key = new StringBuilder("MOMENTUM:").append(interval.name());
        for (Pivot pivot : pivots) {
            key.append(':').append(pivot.bucketStart());
        }
        return key.toString();
    }

    /**
     * 원래 근거 범위를 지금 봉으로 다시 계산해도 같은 굴곡 네 개가 나오는지 본다.
     * 그 범위의 봉을 하나도 구하지 못하면 판단할 수 없으므로 유효로 둔다(조회 공백만으로 근거를 철회하지 않는다).
     */
    private static boolean basisStillValid(Basis basis, List<Candle> retainedCandles) {
        List<Candle> candles = closedCandles(retainedCandles, basis.windowStart(), basis.windowEnd(), basis.interval());
        if (candles.isEmpty()) {
            return true;
        }

        List<Pivot> normalized = normalizedPivots(candles);
        if (normalized.size() < 4) {
            return false;
        }

        List<Pivot> lastFour = normalized.subList(normalized.size() - 4, normalized.size());
        return directionOf(lastFour) == directionOf(basis.pivots())
                && signalKey(basis.interval(), lastFour).equals(signalKey(basis.interval(), basis.pivots()));
    }

    /** 근거 하나를 INVALIDATED로 돌려줄 목록에 넣고, 잔량이 남은 연결 주문은 취소 목록에 넣는다. 같은 근거를 두 번 넣지 않는다. */
    private static void invalidate(SignalSnapshot snapshot, BotDecisionReason reason, List<Long> cancellations, List<Signal> signals) {
        Signal original = snapshot.signal();

        // 이미 무효화 목록에 넣은 근거면 다시 넣지 않는다.
        if (signals.stream().anyMatch(signal -> signal.key().equals(original.key())
                && signal.status() == BotOrderSignalStatus.INVALIDATED)) {
            return;
        }

        // 잔량이 남은 연결 주문은 취소 목록에 넣는다.
        if (snapshot.orderId() != null && snapshot.remainingQuantity() > 0L && !cancellations.contains(snapshot.orderId())) {
            cancellations.add(snapshot.orderId());
        }

        signals.add(original.invalidate(reason));
    }
}
