package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.domain.BotOrderSignalStatus;

import com.dfkef.footballstock.bot.domain.BotDecisionReason;

import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Signal;
import com.dfkef.footballstock.bot.dto.BotDecisionData.SignalSnapshot;
import com.dfkef.footballstock.bot.dto.BotVisibleEvent;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.dto.PanicData;
import com.dfkef.footballstock.feed.domain.EventType;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * 공포형 투자자 (§7.2) — 악재에는 급히 팔고, 호재에는 일부 현금으로 안도 매수한다.
 * 시간 부족 시 가장 먼저 잘리는 컷 순서 1번 전략.
 * <p>
 * 한 틱에 악재와 호재가 함께 보여도 악재 매도를 먼저 선택한다. 악재가 없을 때만
 * 호재 매수를 검토하므로, 이벤트 다리는 매수·매도 중 하나만 나간다. 다만 같은 방향의
 * 라이브 평점 밸브 주문이 더해질 수 있어 한 번의 평가는 최대 2건까지 반환한다.
 * <p>
 * 비율은 BP 정수로 계산한다. 1BP는 0.01%, 100BP는 1%, 10,000BP는 100%다.
 * 예를 들어 dumpRate 0.05는 500BP이며 기준가의 95%에 매도 주문을 낸다.
 * 가격·예산·수량은 정수 단위이므로 나눗셈의 나머지는 버린다.
 */
@Component
public class PanicStrategy implements BotStrategy {

    /** 안도 매수·매수 밸브 가격의 고정 할증률. 200BP는 기준가 대비 2%다. */
    private static final long RELIEF_BUY_PREMIUM_BP = 200L;

    /** 매도 밸브 가격의 고정 할인율. 200BP는 기준가 대비 2%다. */
    private static final long VALVE_SELL_DISCOUNT_BP = 200L;

    /** 같은 방향 이벤트가 다건일 때 수량 비율에 곱하는 배수의 상한. */
    private static final long MAX_EVENT_DIRECTION_MULTIPLIER = 2L;

    /** 매수 밸브가 열리는 평점 하한(milli). 이 값부터 0.1(=100milli)마다 1계단이다. */
    private static final int RATING_BUY_THRESHOLD_MILLI = 7_000;

    /** 매도 밸브가 열리는 평점 상한(milli). 이 값 밑으로 0.1(=100milli)마다 1계단이다. */
    private static final int RATING_SELL_THRESHOLD_MILLI = 6_500;

    /** 평점 계단 하나의 폭(milli). 0.1 평점마다 1계단이다. */
    private static final int RATING_STEP_MILLI = 100;

    /** 계단 하나가 가용 자산에서 차지하는 비율. 200BP는 2%다. */
    private static final long RATING_STEP_BP = 200L;

    /** 보이면 즉시 투매를 검토하는 악재 타입. */
    private static final Set<EventType> BAD_EVENTS = Set.of(
            EventType.INJURY,
            EventType.RED_CARD,
            EventType.SUSPENSION
    );

    /** 악재가 없을 때 안도 매수를 검토하는 호재 타입. */
    private static final Set<EventType> GOOD_EVENTS = Set.of(
            EventType.GOAL,
            EventType.ASSIST,
            EventType.RETURN
    );

    /** 이벤트 한 건의 판정 결과. */
    private enum EventJudgement {
        BAD, GOOD, NEUTRAL
    }

    /**
     * 봇에게 보이는 이벤트와 라이브 평점으로 이번 틱의 주문 의도를 결정한다.
     * 처리 순서는 이벤트 판정(악재 우선 매도, 호재 매수), 라이브 평점 밸브다.
     * 계산된 수량이 1주보다 작으면 조용히 관망한다.
     * <p>
     * 구현 순서:
     * <ol>
     *   <li>보이는 이벤트를 판정표로 악재·호재·중립으로 나누고 방향별로 센다.
     *   <li>같은 틱에 악재와 호재가 같이 보이면 악재 방향을 우선한다. 버려진 호재는 잊는다.
     *   <li>안도 매수와 매수 밸브가 함께 쓰는 기준가 2% 할증가를 미리 구해 둔다.
     *   <li>이벤트 주문이 쓰고 남은 자산을 밸브가 이어 쓸 수 있도록 미리 잡아 둔다.
     *   <li>dumpRate는 기준가에서 내릴 비율, dumpPortion은 가용 재고 중 팔 비율이다.
     *   <li>매도가는 기준가에서 dumpRate만큼 내리고, 같은 방향 악재가 여러 건이면
     *       dumpPortion을 두 배까지 키운다.
     *   <li>buyPortion은 가용 현금 중 이번 안도 매수에 사용할 비율이다.
     *   <li>같은 방향 호재가 여러 건이면 buyPortion도 두 배까지 키우고, 주문가 × 수량 +
     *       올림수수료가 배정 예산을 넘지 않는 최대 정수 수량을 고른다.
     *   <li>평점이 없으면 밸브·워터마크 모두 정지한다.
     *   <li>매수·매도 계단은 각각 (현재 계단 − 이미 낸 계단)이다.
     *   <li>악재가 매도를 냈으면 매수 밸브를, 호재가 매수를 냈으면 매도 밸브를 생략한다.
     *       같은 방향이면 이벤트가 쓰고 남은 자산으로 밸브가 이어 낸다.
     * </ol>
     *
     * 위 계산은 {@link #calculateOrders}에 그대로 있다. {@code panicInput}이 있으면(근거 저장 경로) 그 계산을 감싸
     * 아래 순서로 판단을 만든다.
     * <ol>
     *   <li>경기별 저장 상태(첫 평점 여부·워터마크)를 복구한다. 다른 경기의 상태면 버린다.</li>
     *   <li>살아 있는 근거를 다시 본다. 평점 근거는 현재 평점이 구간을 벗어나면, 사건 근거는 정정으로 뜻이 바뀌면 무효화한다.</li>
     *   <li>이미 근거로 쓴 사건을 빼고 새 사건만 판정표로 나눈다. 같은 사건 묶음을 이미 썼으면 사건 주문을 만들지 않는다.</li>
     *   <li>{@link #calculateOrders}로 사건 주문만, 사건+평점 주문을 각각 계산해 둔다.</li>
     *   <li>사건 기회를 {@link #acceptOpportunity}로 고정한다(반대 방향 잔량 무효화, 방향별 3건 한도).</li>
     *   <li>첫 평점이 아닌 새 평점이면 평점 기회를 고정한다. 사건과 반대 방향이면 SKIPPED({@code EVENT_PRIORITY})로 계단만 소비한다.</li>
     *   <li>워터마크를 올리거나 내리고, 경기별 상태와 관측을 돌려준다.</li>
     * </ol>
     *
     * @param ctx 지연 필터를 통과한 이벤트·새 평점·저장 근거와 예약 제외 가용 자산
     * @return 명시 취소·저장 상태·관측·고정 의도를 묶은 판단. 새 주문은 이벤트·밸브 순서
     */
    @Override
    public Decision evaluate(BotContext ctx) {
        PanicData.Input input = ctx.panicInput();

        // 근거 저장 입력이 없는 호출(기존 일반 경로)은 계산 결과만 돌려준다.
        if (input == null) {
            return calculateOrders(ctx);
        }

        /*
            1단계: 경기별 첫 유효 관측과 기존 워터마크를 복구한다.
                  FT 뒤에도 마지막 기준은 유지한다. 다른 경기의 상태면 버린다
         */
        PanicData.State previous = input.state();
        Long fixtureId = input.fixtureId() != null
                ? input.fixtureId()
                : previous == null ? null : previous.fixtureId();

        if (previous != null && !Objects.equals(previous.fixtureId(), fixtureId)) {
            previous = null;
        }

        boolean baselineSeen = previous != null && previous.baselineSeen();
        int buyWatermark = previous == null ? ctx.buyRatingUpperBoundMilli() : previous.buyRatingUpperBoundMilli();
        int sellWatermark = previous == null ? ctx.sellRatingLowerBoundMilli() : previous.sellRatingLowerBoundMilli();

        // 지금 유효한 평점 — 이번에 새 평점이 없으면 마지막으로 본 평점을 이어 쓴다(근거 유지 검사용).
        Integer currentRating = ctx.ratingMilli() != null
                ? ctx.ratingMilli()
                : previous == null ? null : previous.lastRatingMilli();

        // 이번 틱에 처음 보는 평점 스냅샷이 있는지, 그리고 그것이 이 경기의 첫 유효 평점(기준만 세움)인지.
        boolean newRating = input.ratingSnapshotId() != null && ctx.ratingMilli() != null && fixtureId != null;
        boolean firstRating = newRating && !baselineSeen;

        List<Long> cancellations = new ArrayList<>();
        List<Signal> signals = new ArrayList<>();
        List<OrderIntent> orderIntents = new ArrayList<>();

        /*
            2단계: 살아 있는 근거를 다시 본다.
                  현재 유효 평점의 구간과 원래 공동 사건 근거를 신규 참여 여부와 독립적으로 검증한다.
                  평점 근거는 현재 평점이 구간을 벗어나면, 사건 근거는 정정으로 뜻이 바뀌면 무효화한다
         */
        for (SignalSnapshot snapshot : input.signals()) {
            if (!snapshot.active() || snapshot.signal().panicBasis() == null) {
                continue;
            }

            PanicData.Basis original = snapshot.signal().panicBasis();
            BotDecisionReason reason = null;

            if (original.ratingSnapshotId() != null && Objects.equals(original.fixtureId(), fixtureId)
                    && currentRating != null && snapshot.signal().intent() != null) {
                // 평점 근거: 매수는 매수 구간 아래로, 매도는 매도 구간 위로 벗어나면 끝낸다.
                OrderSide side = snapshot.signal().intent().side();
                if (side == OrderSide.BUY && currentRating < RATING_BUY_THRESHOLD_MILLI
                        || side == OrderSide.SELL && currentRating >= RATING_SELL_THRESHOLD_MILLI) {
                    reason = BotDecisionReason.RATING_BOUNDARY;
                }
            } else if (!original.events().isEmpty() && !input.activeEvents().isEmpty()
                    && !eventBasisStillValid(original.events(), input.activeEvents())) {
                // 사건 근거: 정정으로 뜻이 바뀌었으면 끝낸다.
                reason = BotDecisionReason.EVENT_CORRECTED;
            }

            if (reason != null) {
                invalidate(snapshot, reason, cancellations, signals);
            }
        }

        /*
            3단계: 새 사건만 기존 판정표로 묶고 이미 소비한 공동 자연키는 다시 계산하지 않는다
         */
        List<BotVisibleEvent> badEvents = new ArrayList<>();
        List<BotVisibleEvent> goodEvents = new ArrayList<>();

        List<Long> consumedEventIds = input.signals().stream()
                .filter(snapshot -> snapshot.signal().panicBasis() != null)
                .flatMap(snapshot -> snapshot.signal().panicBasis().events().stream())
                .map(PanicData.EventBasis::eventId)
                .toList();

        for (BotVisibleEvent event : ctx.visibleEvents()) {
            if (consumedEventIds.contains(event.eventId())) {
                continue;
            }

            EventJudgement judgement = judge(event, ctx);
            if (judgement == EventJudgement.BAD) {
                badEvents.add(event);
            } else if (judgement == EventJudgement.GOOD) {
                goodEvents.add(event);
            }
        }

        boolean eventIsSell = !badEvents.isEmpty();
        boolean eventIsBuy = !eventIsSell && !goodEvents.isEmpty();

        /*
            4단계: 이번 사건 주문의 공동 근거를 만든다.
                  악재가 있으면 악재들, 없으면 호재들이다. 같은 사건 묶음을 이미 썼으면 사건 주문을 만들지 않는다
         */
        List<BotVisibleEvent> contributing = eventIsSell ? badEvents : goodEvents;

        List<PanicData.EventBasis> eventEvidence = contributing.stream()
                .map(event -> {
                    PanicData.EventBasis stored = input.activeEvents().stream()
                            .filter(current -> current.eventId() == event.eventId())
                            .findFirst()
                            .orElse(null);
                    return new PanicData.EventBasis(
                            event.eventId(),
                            stored == null ? fixtureId : stored.fixtureId(),
                            event.eventType(),
                            event.externalPlayerId(),
                            event.externalTeamId(),
                            event.supersededEventType(),
                            event.supersededExternalPlayerId(),
                            stored == null ? null : stored.minute(),
                            stored == null ? null : stored.supersedesEventId());
                })
                .toList();

        List<Long> eventFixtureIds = eventEvidence.stream()
                .map(PanicData.EventBasis::fixtureId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        // 공동 근거가 한 경기에서만 나왔으면 그 경기 ID를, 여러 경기에 걸치면 null을 근거 경기로 둔다.
        PanicData.Basis eventBasis = new PanicData.Basis(
                eventFixtureIds.size() == 1 ? eventFixtureIds.getFirst() : null,
                null,
                null,
                eventEvidence);

        String eventKey = eventKey(eventBasis.events());
        boolean consumedEvent = !contributing.isEmpty()
                && input.signals().stream().anyMatch(snapshot -> eventKey.equals(snapshot.signal().key()));

        List<BotVisibleEvent> calculationEvents = consumedEvent
                ? List.of()
                : ctx.visibleEvents().stream()
                        .filter(event -> !consumedEventIds.contains(event.eventId()))
                        .toList();

        /*
            5단계: 기존 계산식을 두 번 돌린다. calculated = 사건 + 평점 밸브, eventOnly = 사건만.
                  calculated는 [사건 주문, 밸브 주문] 순서라, eventOnly의 길이가 곧 밸브 주문의 자리(ratingIndex)다
         */
        Integer calculationRating = newRating && !firstRating ? ctx.ratingMilli() : null;
        BotContext calculationContext = ctx.forPanicCalculation(calculationRating, buyWatermark, sellWatermark, calculationEvents);
        List<OrderIntent> calculated = calculateOrders(calculationContext).newOrders();

        List<OrderIntent> eventOnly = calculationEvents.isEmpty()
                ? List.of()
                : calculateOrders(ctx.forPanicCalculation(null, buyWatermark, sellWatermark, calculationEvents)).newOrders();

        int ratingIndex = eventOnly.size();

        /*
            6단계: 사건 기회를 고정한다.
                  기존 방향 주문은 유지하며, PENDING을 포함한 방향별 세 자리 안에서 새 의도를 고정한다
         */
        if (!contributing.isEmpty() && !consumedEvent) {
            OrderIntent intent = eventOnly.isEmpty() ? null : eventOnly.getFirst();

            // 매수면 고정 예산 = 가용 현금 × buyPortion × min(호재 수, 2). 매도는 예산이 없다.
            long budgetUnit = 0L;
            if (eventIsBuy) {
                int portionBp = BotStrategy.rateBp(ctx.params(), "buyPortion");
                long multipliedBp = Math.min(
                        Math.multiplyExact(portionBp, Math.min(contributing.size(), MAX_EVENT_DIRECTION_MULTIPLIER)),
                        BP_DENOMINATOR);
                budgetUnit = Math.floorDiv(Math.multiplyExact(ctx.availableBalanceUnit(), multipliedBp), BP_DENOMINATOR);
            }

            acceptOpportunity(input, eventKey, eventIsSell ? OrderSide.SELL : OrderSide.BUY,
                    intent, budgetUnit, eventBasis, null, cancellations, signals, orderIntents);
        }

        /*
            7단계: 첫 평점이 아닌 새 평점이면 평점 기회를 고정한다.
                  이벤트 우선으로 생략한 계단도 소비한다. 첫 유효 평점은 주문 없이 기준만 세운다
         */
        if (newRating && !firstRating) {
            // 매수·매도 계단은 각각 (현재 계단 − 이미 낸 계단)이다.
            long buyStepsNow = ctx.ratingMilli() < RATING_BUY_THRESHOLD_MILLI ? 0L
                    : Math.floorDiv(ctx.ratingMilli() - RATING_BUY_THRESHOLD_MILLI, RATING_STEP_MILLI) + 1L;
            long buyStepsPaid = buyWatermark < RATING_BUY_THRESHOLD_MILLI ? 0L
                    : Math.floorDiv(buyWatermark - RATING_BUY_THRESHOLD_MILLI, RATING_STEP_MILLI) + 1L;
            long sellStepsNow = ctx.ratingMilli() >= RATING_SELL_THRESHOLD_MILLI ? 0L
                    : Math.floorDiv(RATING_SELL_THRESHOLD_MILLI - 1L - ctx.ratingMilli(), RATING_STEP_MILLI) + 1L;
            long sellStepsPaid = sellWatermark >= RATING_SELL_THRESHOLD_MILLI ? 0L
                    : Math.floorDiv(RATING_SELL_THRESHOLD_MILLI - 1L - sellWatermark, RATING_STEP_MILLI) + 1L;

            long buySteps = Math.max(0L, buyStepsNow - buyStepsPaid);
            long sellSteps = Math.max(0L, sellStepsNow - sellStepsPaid);

            if (buySteps > 0L || sellSteps > 0L) {
                OrderSide side = buySteps > 0L ? OrderSide.BUY : OrderSide.SELL;

                // 이번 사건 주문과 반대 방향이면 사건이 우선이다. 주문은 내지 않고 이 평점 계단만 소비한다.
                boolean suppressed = !consumedEvent && (side == OrderSide.BUY ? eventIsSell : eventIsBuy);
                OrderIntent intent = suppressed || calculated.size() <= ratingIndex ? null : calculated.get(ratingIndex);

                // 밸브 예산은 사건 매수가 쓰고 남은 현금 기준이다(같은 방향이면 이어 쓴다).
                long remainingBalance = ctx.availableBalanceUnit();
                if (!eventOnly.isEmpty() && eventOnly.getFirst().side() == OrderSide.BUY) {
                    OrderIntent eventIntent = eventOnly.getFirst();
                    long costUnit = Math.multiplyExact(Money.ptToUnit(eventIntent.price()), eventIntent.quantity());
                    remainingBalance -= Math.addExact(costUnit, Money.feeCeilUnit(costUnit, ctx.feeRateBp()));
                }

                long budgetUnit = side == OrderSide.BUY
                        ? Math.floorDiv(
                                Math.multiplyExact(remainingBalance,
                                        Math.min(Math.multiplyExact(buySteps, RATING_STEP_BP), BP_DENOMINATOR)),
                                BP_DENOMINATOR)
                        : 0L;

                String key = "PANIC:RATING:" + fixtureId + ':' + input.ratingSnapshotId();
                PanicData.Basis ratingBasis = new PanicData.Basis(fixtureId, input.ratingSnapshotId(), ctx.ratingMilli(), List.of());

                acceptOpportunity(input, key, side, intent, budgetUnit, ratingBasis,
                        suppressed ? BotDecisionReason.EVENT_PRIORITY : null,
                        cancellations, signals, orderIntents);
            }
        }

        /*
            8단계: 워터마크를 올리거나 내린다.
                  첫 평점이면 그 평점을 기준선으로 세운다
         */
        if (newRating) {
            if (firstRating) {
                baselineSeen = true;
                buyWatermark = ctx.ratingMilli();
                sellWatermark = ctx.ratingMilli();
            } else {
                buyWatermark = Math.max(buyWatermark, ctx.ratingMilli());
                sellWatermark = Math.min(sellWatermark, ctx.ratingMilli());
            }
        }

        /*
            9단계: 경기별 상태와 관측을 돌려준다.
                  경기 없는 뉴스만 본 틱은 저장할 경기별 상태가 없다
         */
        Long teamId = ctx.externalTeamId() != null
                ? ctx.externalTeamId()
                : previous == null ? null : previous.externalTeamId();

        PanicData.State state = fixtureId == null
                ? null
                : new PanicData.State(fixtureId, baselineSeen, currentRating, buyWatermark, sellWatermark, teamId);

        return new Decision(orderIntents, cancellations, null, state, signals, input.observations());
    }

    /**
     * 기존 가격·수량·이벤트 우선·잔여 자산 계산을 새 근거 저장 경로에서도 그대로 사용한다.
     * <p>
     * 넘겨받은 컨텍스트의 사건·평점·워터마크만 보고 주문 의도를 계산한다. 근거 저장·취소·한도는 다루지 않는다.
     * 호출: {@link #evaluate}(근거 저장 입력이 없으면 이것만, 있으면 사건만·사건+평점 두 번).
     */
    private Decision calculateOrders(BotContext ctx) {
        List<OrderIntent> orderIntents = new ArrayList<>();

        /*
            1. 보이는 이벤트를 판정표로 악재·호재·중립으로 나누고 방향별로 센다.
            for문으로 쓴 이유: long 변수 때문에
        */

        long badEventCount = 0L;
        long goodEventCount = 0L;
        for (BotVisibleEvent event : ctx.visibleEvents()) {
            EventJudgement judgement = judge(event, ctx);
            if (judgement == EventJudgement.BAD) {
                badEventCount++;
            } else if (judgement == EventJudgement.GOOD) {
                goodEventCount++;
            }
        }

        /*
            2. 같은 틱에 악재와 호재가 같이 보이면 악재 방향을 우선한다. 버려진 호재는 잊는다.
         */
        boolean eventIsSell = badEventCount > 0L;
        boolean eventIsBuy = !eventIsSell && goodEventCount > 0L;

        /*
            3. 안도 매수와 매수 밸브가 함께 쓰는 기준가 2% 할증가를 미리 구해 둔다.
         */
        long reliefBuyPricePt = Math.floorDiv(
                Math.multiplyExact(ctx.referencePricePt(), BotStrategy.BP_DENOMINATOR + RELIEF_BUY_PREMIUM_BP),
                BotStrategy.BP_DENOMINATOR
        );

        /*
            4. 이벤트 주문이 쓰고 남은 자산을 밸브가 이어 쓸 수 있도록 미리 잡아 둔다.
            이벤트가 없거나 반대 방향이면 가용 자산 그대로가 밸브의 기준 금액이 된다.
         */
        long remainingBalanceUnit = ctx.availableBalanceUnit();
        long remainingQuantity = ctx.availableQuantity();

        if (eventIsSell) {

            /*
                5. dumpRate는 기준가에서 내릴 비율, dumpPortion은 가용 재고 중 팔 비율이다.
             */
            int dumpRateBp = BotStrategy.rateBp(ctx.params(), "dumpRate");
            int dumpPortionBp = BotStrategy.rateBp(ctx.params(), "dumpPortion");
            if (dumpRateBp < 0 || dumpRateBp >= BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("dumpRate must be in [0, 1)");
            }
            if (dumpPortionBp <= 0 || dumpPortionBp > BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("dumpPortion must be in (0, 1]");
            }

            /*
                6. 매도가는 기준가에서 dumpRate만큼 내린다. 같은 방향 악재가 n건이면
                dumpPortion에 min(n, 2)를 곱하고, 곱한 비율이 100%를 넘지 않도록 자른다.
             */
            long sellPricePt = Math.floorDiv(
                    Math.multiplyExact(ctx.referencePricePt(), BotStrategy.BP_DENOMINATOR - dumpRateBp),
                    BotStrategy.BP_DENOMINATOR
            );
            long dumpPortionMultipliedBp = Math.min(
                    Math.multiplyExact(dumpPortionBp, Math.min(badEventCount, MAX_EVENT_DIRECTION_MULTIPLIER)),
                    BotStrategy.BP_DENOMINATOR
            );
            long sellQuantity = Math.floorDiv(
                    Math.multiplyExact(ctx.availableQuantity(), dumpPortionMultipliedBp),
                    BotStrategy.BP_DENOMINATOR
            );

            // 비율을 적용한 결과가 1주 미만이면 0주 주문 대신 관망한다.
            if (sellQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.SELL, sellPricePt, sellQuantity));
            }
            remainingQuantity = ctx.availableQuantity() - sellQuantity;

        } else if (eventIsBuy) {

            /*
                7. buyPortion은 가용 현금 중 이번 안도 매수에 사용할 비율이다.
             */

            int buyPortionBp = BotStrategy.rateBp(ctx.params(), "buyPortion");
            if (buyPortionBp <= 0 || buyPortionBp > BotStrategy.BP_DENOMINATOR) {
                throw new IllegalArgumentException("buyPortion must be in (0, 1]");
            }

            /*
                8. 같은 방향 호재가 n건이면 buyPortion에 min(n, 2)를 곱하고,
                   곱한 비율이 100%를 넘지 않도록 자른다.
                   주문가 × 수량 + 올림수수료 ≤ 배정 예산을 만족하는 최대 정수 수량을 고른다.

                   잔액은 unit, 가격은 pt이므로 Money.ptToUnit으로 단위를 맞춘다.
             */
            long buyPortionMultipliedBp = Math.min(
                    Math.multiplyExact(buyPortionBp, Math.min(goodEventCount, MAX_EVENT_DIRECTION_MULTIPLIER)),
                    BotStrategy.BP_DENOMINATOR
            );
            long buyBudgetUnit = Math.floorDiv(
                    Math.multiplyExact(ctx.availableBalanceUnit(), buyPortionMultipliedBp),
                    BotStrategy.BP_DENOMINATOR
            );
            long buyQuantity = Math.floorDiv(
                    Math.multiplyExact(buyBudgetUnit, BotStrategy.BP_DENOMINATOR),
                    Math.multiplyExact(Money.ptToUnit(reliefBuyPricePt), BotStrategy.BP_DENOMINATOR + ctx.feeRateBp())
            );

            // 배정 예산이 1주 가격보다 작으면 0주 주문 대신 관망한다.
            long spentUnit = 0L;
            if (buyQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.BUY, reliefBuyPricePt, buyQuantity));
                long costUnit = Math.multiplyExact(Money.ptToUnit(reliefBuyPricePt), buyQuantity);
                spentUnit = Math.addExact(costUnit, Money.feeCeilUnit(costUnit, ctx.feeRateBp()));
            }
            remainingBalanceUnit = ctx.availableBalanceUnit() - spentUnit;
        }

        /*
            9. 평점이 없으면 밸브·워터마크 모두 정지한다.
         */
        if (ctx.ratingMilli() == null) {
            return Decision.orders(orderIntents);
        }

        /*
            10. 매수·매도 계단은 각각 (현재 계단 − 이미 낸 계단)이다. milli 값을 먼저
            빼면 워터마크 근처에서 반올림 오차가 생기므로, 계단 수를 따로 구한 뒤에 뺀다.
         */
        int ratingMilli = ctx.ratingMilli();
        long buyStepsNow = ratingMilli < RATING_BUY_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(ratingMilli - RATING_BUY_THRESHOLD_MILLI, RATING_STEP_MILLI) + 1L;
        long buyStepsPaid = ctx.buyRatingUpperBoundMilli() < RATING_BUY_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(ctx.buyRatingUpperBoundMilli() - RATING_BUY_THRESHOLD_MILLI, RATING_STEP_MILLI) + 1L;
        long buySteps = Math.max(0L, buyStepsNow - buyStepsPaid);

        long sellStepsNow = ratingMilli >= RATING_SELL_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(RATING_SELL_THRESHOLD_MILLI - 1L - ratingMilli, RATING_STEP_MILLI) + 1L;
        long sellStepsPaid = ctx.sellRatingLowerBoundMilli() >= RATING_SELL_THRESHOLD_MILLI ? 0L
                : Math.floorDiv(RATING_SELL_THRESHOLD_MILLI - 1L - ctx.sellRatingLowerBoundMilli(), RATING_STEP_MILLI) + 1L;
        long sellSteps = Math.max(0L, sellStepsNow - sellStepsPaid);

        /*
            11. 악재 이벤트가 매도를 냈으면 매수 밸브는 생략하고,
                호재 이벤트가 매수를 냈으면 매도 밸브는 생략한다(대칭 규칙).
                같은 방향이면 이벤트가 쓰고 남은 자산을 밸브가 이어 쓴다.
         */
        if (buySteps > 0L && !eventIsSell) {
            long buyStepBp = Math.min(Math.multiplyExact(buySteps, RATING_STEP_BP), BotStrategy.BP_DENOMINATOR);
            long buyBudgetUnit = Math.floorDiv(
                    Math.multiplyExact(remainingBalanceUnit, buyStepBp), BotStrategy.BP_DENOMINATOR);
            long buyQuantity = Math.floorDiv(
                    Math.multiplyExact(buyBudgetUnit, BotStrategy.BP_DENOMINATOR),
                    Math.multiplyExact(Money.ptToUnit(reliefBuyPricePt), BotStrategy.BP_DENOMINATOR + ctx.feeRateBp())
            );
            if (buyQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.BUY, reliefBuyPricePt, buyQuantity));
            }
        } else if (sellSteps > 0L && !eventIsBuy) {
            long sellStepBp = Math.min(Math.multiplyExact(sellSteps, RATING_STEP_BP), BotStrategy.BP_DENOMINATOR);
            long valveSellPricePt = Math.floorDiv(
                    Math.multiplyExact(ctx.referencePricePt(), BotStrategy.BP_DENOMINATOR - VALVE_SELL_DISCOUNT_BP),
                    BotStrategy.BP_DENOMINATOR
            );
            long sellQuantity = Math.floorDiv(
                    Math.multiplyExact(remainingQuantity, sellStepBp), BotStrategy.BP_DENOMINATOR);
            if (sellQuantity > 0L) {
                orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.SELL, valveSellPricePt, sellQuantity));
            }
        }

        return Decision.orders(orderIntents);
    }

    /** 사건 근거 키 = {@code PANIC:EVENT:사건ID…}(ID 오름차순). 같은 사건 묶음이면 순서와 무관하게 같은 키다. */
    private static String eventKey(List<PanicData.EventBasis> events) {
        StringBuilder key = new StringBuilder("PANIC:EVENT");
        events.stream()
                .mapToLong(PanicData.EventBasis::eventId)
                .sorted()
                .forEach(id -> key.append(':').append(id));

        return key.toString();
    }

    /**
     * 저장된 공동 근거의 사건 하나하나가 지금도 같은 뜻으로 남아 있는지 본다.
     * <p>
     * 원래 사건마다 현재 사건 중 짝을 찾는다 — 그 사건을 정정한 말단 → 같은 ID → 뜻이 같은 다른 행 순서다.
     * 짝이 없거나 짝의 뜻(종류·경기·분·선수·팀)이 다르면 근거가 바뀐 것이다. 한 현재 사건은 한 번만 짝이 된다.
     */
    private static boolean eventBasisStillValid(List<PanicData.EventBasis> original, List<PanicData.EventBasis> active) {
        List<PanicData.EventBasis> unmatched = new ArrayList<>(active);

        for (PanicData.EventBasis event : original) {
            // 원본의 명시적 정정을 먼저 확인해 다른 분의 별도 사건이 옛 근거를 대체하지 못하게 한다.
            PanicData.EventBasis successor = unmatched.stream()
                    .filter(current -> Objects.equals(current.supersedesEventId(), event.eventId()))
                    .findFirst()
                    .orElse(null);

            // 정정이 없으면 같은 ID를 찾는다.
            PanicData.EventBasis sameId = unmatched.stream()
                    .filter(current -> current.eventId() == event.eventId())
                    .findFirst()
                    .orElse(null);

            PanicData.EventBasis current = successor != null ? successor : sameId;

            // 둘 다 없으면 뜻이 같은 다른 행을 찾는다.
            if (current == null) {
                current = unmatched.stream()
                        .filter(candidate -> sameEventMeaning(event, candidate))
                        .findFirst()
                        .orElse(null);
            }

            if (current == null || !sameEventMeaning(event, current)) {
                return false;
            }

            // 한 현재 사건은 한 번만 짝이 된다.
            unmatched.remove(current);
        }

        return true;
    }

    /** 두 사건의 뜻이 같은지. 원래 근거에 값이 없는 칸(null)은 비교하지 않는다. */
    private static boolean sameEventMeaning(PanicData.EventBasis original, PanicData.EventBasis current) {
        return current.eventType() == original.eventType()
                && (original.fixtureId() == null || Objects.equals(current.fixtureId(), original.fixtureId()))
                && (original.minute() == null || Objects.equals(current.minute(), original.minute()))
                && (original.externalPlayerId() == null || Objects.equals(current.externalPlayerId(), original.externalPlayerId()))
                && (original.externalTeamId() == null || Objects.equals(current.externalTeamId(), original.externalTeamId()))
                && (original.supersededEventType() == null || current.supersededEventType() == original.supersededEventType())
                && (original.supersededExternalPlayerId() == null || Objects.equals(current.supersededExternalPlayerId(), original.supersededExternalPlayerId()));
    }

    /**
     * 사건·평점 기회 하나를 근거로 고정한다. 이미 같은 키가 있으면 아무것도 하지 않는다.
     * <p>
     * 생략 사유는 이 순서로 정한다 — 넘겨받은 사유(예: 사건 우선) → 비참여 틱 → 0주 → 같은 방향 3건 한도.
     * 사유가 없으면 PENDING 근거와 새 주문을, 있으면 SKIPPED 근거만 남긴다. 어느 쪽이든 같은 기회는 다시 쓰지 않는다.
     *
     * @param direction 이번 판단 방향. 실제 판단이면 반대 방향 활성 근거를 무효화한다
     * @param intent 계산된 주문 의도. 0주면 {@code null}
     * @param skippedReason 호출부가 미리 정한 생략 사유. 없으면 {@code null}
     */
    private static void acceptOpportunity(PanicData.Input input, String key, OrderSide direction, OrderIntent intent, long budgetUnit,
                                          PanicData.Basis basis, BotDecisionReason skippedReason,
                                          List<Long> cancellations, List<Signal> signals, List<OrderIntent> orderIntents) {
        /*
            1단계: 이미 같은 키가 있으면 아무것도 하지 않는다
         */
        if (input.signals().stream().anyMatch(snapshot -> key.equals(snapshot.signal().key()))) {
            return;
        }

        /*
            2단계: 새 유효 반대 판단은 접수 가능 여부와 독립적으로 잔량을 정리한다.
                  악재 우선으로 생략된 반대 평점은 실제 방향 판단이 아니므로 적용하지 않는다
         */
        if (skippedReason == null) {
            for (SignalSnapshot snapshot : input.signals()) {
                if (snapshot.active() && snapshot.signal().intent() != null
                        && snapshot.signal().intent().side() != direction) {
                    invalidate(snapshot, BotDecisionReason.OPPOSITE_SIGNAL, cancellations, signals);
                }
            }
        }

        /*
            3단계: 생략 사유를 정한다.
                  넘겨받은 사유 → 비참여 틱 → 0주 → 같은 방향 3건 한도 순서다
         */
        BotDecisionReason reason = skippedReason;
        if (reason == null && !input.allowNewOrders()) {
            reason = BotDecisionReason.NOT_PARTICIPATING;
        }
        if (reason == null && intent == null) {
            reason = BotDecisionReason.ZERO_ASSETS;
        }
        if (reason == null) {
            // 같은 방향 활성 근거(이번에 무효화한 것 제외) + 이번 판단에서 이미 추가한 같은 방향 주문.
            long existingCount = input.signals().stream()
                    .filter(SignalSnapshot::active)
                    .filter(snapshot -> snapshot.signal().intent() != null && snapshot.signal().intent().side() == intent.side())
                    .filter(snapshot -> signals.stream().noneMatch(update -> update.key().equals(snapshot.signal().key())
                            && update.status() == BotOrderSignalStatus.INVALIDATED))
                    .count();
            long newCount = orderIntents.stream()
                    .filter(order -> order.side() == intent.side())
                    .count();

            if (existingCount + newCount >= 3L) {
                reason = BotDecisionReason.ACTIVE_ORDER_CAP;
            }
        }

        /*
            4단계: 사유가 없으면 PENDING 근거와 새 주문을, 있으면 SKIPPED 근거만 남긴다
         */
        if (reason == null) {
            signals.add(new Signal(key, intent, budgetUnit, null, basis, BotOrderSignalStatus.PENDING, null));
            orderIntents.add(intent);
        } else {
            signals.add(new Signal(key, null, budgetUnit, null, basis, BotOrderSignalStatus.SKIPPED, reason));
        }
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
        if (snapshot.orderId() != null && snapshot.remainingQuantity() > 0 && !cancellations.contains(snapshot.orderId())) {
            cancellations.add(snapshot.orderId());
        }

        signals.add(original.invalidate(reason));
    }

    /**
     * 이벤트 한 건을 담당 선수 기준 악재·호재·중립으로 판정한다 (§2.3 판정표).
     * {@code VAR_CANCEL}은 이름이 아니라 취소된 원본 타입과 취소 행의 소유자로 판정하며,
     * 그 결과로 바로 반환해 아래 득점자 변경 규칙으로 흘러들지 않는다.
     *
     * @param event 판정할 이벤트
     * @param ctx   본인·상대 팀 판정에 쓰는 담당 선수 컨텍스트
     * @return 이 이벤트의 판정 결과
     */
    private EventJudgement judge(BotVisibleEvent event, BotContext ctx) {
        // 본인 여부: 이벤트 행이나 담당 선수 어느 한쪽이라도 null이면 본인이 아니다.
        boolean isSelf = event.externalPlayerId() != null
                && ctx.externalPlayerId() != null
                && event.externalPlayerId().equals(ctx.externalPlayerId());

        // 상대 팀 여부: 팀 정보가 한쪽이라도 null이면 상대 팀이 아니다.
        boolean isOpponentTeam = event.externalTeamId() != null
                && ctx.externalTeamId() != null
                && !event.externalTeamId().equals(ctx.externalTeamId());

        if (event.eventType() == EventType.VAR_CANCEL) {
            boolean cancelsScoring = event.supersededEventType() == EventType.GOAL
                    || event.supersededEventType() == EventType.ASSIST;
            return (cancelsScoring && isSelf) ? EventJudgement.BAD : EventJudgement.NEUTRAL;
        }

        /*
            득점자 변경: 새 GOAL이 담당 선수의 옛 GOAL·ASSIST를 덮으면 옛 득점자에게 악재다.
            취소와 마찬가지로 원본 타입을 안 보면 판정을 그르친다.
         */
        boolean supersedesAssignedScoring =
                (event.supersededEventType() == EventType.GOAL || event.supersededEventType() == EventType.ASSIST)
                        && event.supersededExternalPlayerId() != null
                        && ctx.externalPlayerId() != null
                        && event.supersededExternalPlayerId().equals(ctx.externalPlayerId());
        if (supersedesAssignedScoring) {
            return EventJudgement.BAD;
        }

        // 본인의 부상·퇴장·징계는 악재다.
        if (isSelf && BAD_EVENTS.contains(event.eventType())) {
            return EventJudgement.BAD;
        }
        // 타인이면서 상대 팀의 GOAL은 악재다.
        if (!isSelf && isOpponentTeam && event.eventType() == EventType.GOAL) {
            return EventJudgement.BAD;
        }
        // 본인의 골·도움·복귀는 호재다.
        if (isSelf && GOOD_EVENTS.contains(event.eventType())) {
            return EventJudgement.GOOD;
        }
        return EventJudgement.NEUTRAL;
    }
}
