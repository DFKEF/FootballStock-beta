package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceLevel;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.OrderUpdatePlan;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceScheduleSettings;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.OrderPlanInput;
import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.ExistingOrder;
import com.dfkef.footballstock.bot.domain.MarketMakerOrderBlockReason;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 수량 기반 MM 가격표 계산기 (FORMULAS §8) — 순수 함수, 거래·DB·Clock을 읽지 않는다.
 * <p>
 * 순판매량 {@code N}과 상장 때 고정한 {@code P₀·Q·H·Δ}로 MM 지정가를 정한다.
 * <pre>{@code
 * A(k) = max(G + 1, P₀ + H + Δ × floorDiv(k, Q)),  G = 2H
 * 현재 N의 j번째 추가 매도(0-based) = A(N + j)
 * 현재 N의 j번째 추가 매수(0-based) = A(N - 1 - j) - G
 * }</pre>
 * 같은 가격이 이어지는 주식은 한 단계로 합친다. 곱셈·덧셈은 검사 연산을 써서 오버플로를
 * 음수 가격으로 흘리지 않고 예외로 드러낸다.
 * <p>
 * <b>왜 있나</b> — MM이 시장에 판 만큼(N) 다음 매도가를 올리고 되산 만큼 내리도록, 가격을 "최근가"가 아니라 "누적 순판매량"에
 * 묶는다. 계산을 DB·주문과 떼어 순수 함수로 두어, 같은 N·자산이면 언제 다시 계산해도 같은 호가가 나오게 한다.
 * <p>
 * <b>호출하는 곳</b> — {@code MarketMakerOrderManager}(정합화 계획), {@code BotSetupService}(상장 때 프로필 고정).
 */
@Component
public class MarketMakerOrderPlanCalculator {

    /** 한 가격 단계의 기본 수량 Q(주). */
    public static final long STEP_QUANTITY = 30L;

    /** 반스프레드 H = 상장가의 0.6%. */
    private static final long HALF_SPREAD_BP = 60L;

    /** 가격 단계 Δ = 상장가의 1%. */
    private static final long STEP_BP = 100L;

    /** bp 분모 — 10,000bp = 100%. */
    private static final long BP_DENOMINATOR = 10_000L;

    /**
     * 상장가로 가격표를 만든다. H·Δ는 pt 내림 후 최소 1pt다.
     * <p>
     * 예: P₀=6,000pt → H=36pt, Δ=60pt, G=72pt. 최초 매도 6,036pt, 최초 매수 5,904pt.
     * <b>호출하는 곳</b> — {@code BotSetupService.setupBots}(상장 때 한 번. 결과는 {@code MarketMakerState}에 고정).
     *
     * @param listingPricePt 상장가 P₀(pt)
     * @return 상장 시 고정할 가격표 프로필
     */
    public PriceScheduleSettings calculateInitialPriceSettings(long listingPricePt) {
        long halfSpreadPt = Math.max(1L, Math.floorDiv(
                Math.multiplyExact(listingPricePt, HALF_SPREAD_BP), BP_DENOMINATOR));

        long stepPt = Math.max(1L, Math.floorDiv(
                Math.multiplyExact(listingPricePt, STEP_BP), BP_DENOMINATOR));

        return new PriceScheduleSettings(listingPricePt, STEP_QUANTITY, halfSpreadPt, stepPt);
    }

    /**
     * 순판매량 좌표 {@code k}의 MM 매도 지정가 {@code A(k)}.
     * <p>
     * {@code floorDiv}는 음수에서도 음의 무한대로 내린다 — Java의 {@code /}를 쓰면 {@code A(-1)}이 {@code A(0)}과 같아진다.
     * <b>호출하는 곳</b> — {@link #plan}(자산이 먼저 떨어졌는지 볼 때 "다음 한 주"의 가격 확인).
     *
     * @param profile 가격표 프로필
     * @param k 순판매량 좌표
     * @return {@code A(k)}(pt)
     */
    public long askPricePt(PriceScheduleSettings profile, long k) {
        return Math.max(
                Math.addExact(profile.gapPt(), 1L),
                rawAskPricePt(profile, Math.floorDiv(k, profile.stepQuantity())));
    }

    /**
     * 현재 {@code N}에서 가까운 가격부터 매도 단계를 만든다. 수량 합이 {@code maxQuantity}에 닿으면 멈춘다.
     * <p>
     * 예: N=1, Q=30이면 첫 단계는 좌표 1~29의 29주(가격 A(1)), 다음 단계는 좌표 30~59의 30주(가격 A(30))이다.
     * <b>호출하는 곳</b> — {@link #plan}(매도 방향).
     *
     * @param profile 가격표 프로필
     * @param netSoldQuantity 현재 순판매량 N
     * @param maxQuantity 만들 최대 수량 — 실제로 팔 수 있는 주식 수
     * @return 가격 오름차순 매도 단계
     */
    public List<PriceLevel> sellLevels(PriceScheduleSettings profile, long netSoldQuantity, long maxQuantity) {
        List<PriceLevel> levelList = new ArrayList<>();

        // 매도가 하한 G + 1 — 이보다 낮으면 짝이 되는 매수가(A − G)가 1pt 미만이 된다.
        long floorPricePt = Math.addExact(profile.gapPt(), 1L);

        // k는 "다음에 팔 한 주"의 좌표다. N에서 시작해 단계를 하나 만들 때마다 그 단계 끝으로 옮긴다.
        long k = netSoldQuantity;
        long total = 0L;

        while (total < maxQuantity) {
            long block = Math.floorDiv(k, profile.stepQuantity());
            long rawPricePt = rawAskPricePt(profile, block);

            // 하한에 걸린 블록은 하한을 벗어나는 첫 블록 직전까지 같은 가격이다.
            long runEnd = rawPricePt > floorPricePt
                    ? Math.multiplyExact(profile.stepQuantity(), Math.addExact(block, 1L))
                    : Math.multiplyExact(profile.stepQuantity(), firstBlockAboveFloor(profile));
            long quantity = Math.min(Math.subtractExact(runEnd, k), maxQuantity - total);

            levelList.add(new PriceLevel(Math.max(floorPricePt, rawPricePt), quantity));
            total += quantity;
            k = runEnd;
        }

        return levelList;
    }

    /**
     * 현재 {@code N}에서 가까운 가격부터 매수 단계를 만든다. 수량 합이 {@code maxQuantity}에 닿으면 멈춘다.
     * <p>
     * 매수가 하한은 {@code (G + 1) - G = 1pt}이며, 하한 구간은 끝없이 같은 가격이라 한 단계로 합친다.
     * <p>
     * 매수는 좌표를 거꾸로 내려간다 — 다음에 되살 한 주는 마지막으로 판 좌표 {@code N - 1}이다.
     * 예: N=1이면 첫 단계는 좌표 0의 1주(가격 A(0)−G), 다음 단계는 좌표 −1~−30의 30주(가격 A(−1)−G)이다.
     * <b>호출하는 곳</b> — {@link #plan}(매수 방향).
     *
     * @param profile 가격표 프로필
     * @param netSoldQuantity 현재 순판매량 N
     * @param maxQuantity 만들 최대 수량 — 실제로 받을 수 있는 외부 주식 수
     * @return 가격 내림차순 매수 단계
     */
    public List<PriceLevel> buyLevels(PriceScheduleSettings profile, long netSoldQuantity, long maxQuantity) {
        List<PriceLevel> levelList = new ArrayList<>();

        long floorPricePt = Math.addExact(profile.gapPt(), 1L);

        // 다음에 되살 한 주는 마지막으로 판 좌표 N - 1이다.
        long k = Math.subtractExact(netSoldQuantity, 1L);
        long total = 0L;

        while (total < maxQuantity) {
            long block = Math.floorDiv(k, profile.stepQuantity());
            long rawPricePt = rawAskPricePt(profile, block);

            // 하한에 닿았으면 그 아래 좌표는 모두 1pt라, 남은 수량 전부를 한 단계로 묶고 끝낸다.
            if (rawPricePt <= floorPricePt) {
                levelList.add(new PriceLevel(floorPricePt - profile.gapPt(), maxQuantity - total));
                break;
            }

            // 블록의 첫 좌표. 이 블록에서 되살 수 있는 수량은 k부터 blockStart까지 (k − blockStart + 1)주다.
            long blockStart = Math.multiplyExact(profile.stepQuantity(), block);
            long quantity = Math.min(Math.addExact(Math.subtractExact(k, blockStart), 1L), maxQuantity - total);

            levelList.add(new PriceLevel(rawPricePt - profile.gapPt(), quantity));
            total += quantity;
            k = Math.subtractExact(blockStart, 1L);
        }

        return levelList;
    }

    /**
     * 현재 가격표·자산·접수 밴드·기존 MM 주문으로 유지·취소·신규 주문 계획을 세운다.
     * <p>
     * 방향마다 가까운 단계부터 본다.
     * <ol>
     *   <li>같은 가격·방향·현재 수수료율의 기존 주문을 우선순위 순으로, 단계 수량을 넘지 않는 만큼 유지한다.
     *       매수는 그 주문의 남은 예약금도 현금 한도 안에 있어야 한다.</li>
     *   <li>모자란 수량은 새 주문으로 낸다. 가격이 접수 밴드 밖이면 새 주문을 내지 않고 그 방향을 멈춘다 —
     *       먼 단계로 건너뛰지 않는다.</li>
     *   <li>매수 새 주문은 수수료를 포함한 남은 현금으로 살 수 있는 만큼만 내고, 모자라면 그 방향을 멈춘다.</li>
     * </ol>
     * 멈춘 뒤의 단계와 가격표에 없는 기존 주문은 모두 취소 대상이다. 같은 입력으로 다시 계획하면
     * 방금 낸 주문을 모두 유지하고 새 주문이 없다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketMakerOrderManager.manageOrders}(바퀴마다 한 번).
     *
     * @param snapshot MM 상태·자산·밴드·기존 주문
     * @return 유지·취소·신규 주문과 방향별 공백 원인
     */
    public OrderUpdatePlan plan(OrderPlanInput snapshot) {
        List<Long> keepOrderIdList = new ArrayList<>();
        List<PriceLevel> newSellList = new ArrayList<>();
        List<PriceLevel> newBuyList = new ArrayList<>();

        /*
            1단계: 매도 단계를 채운다.
                  팔 수 있는 주식(MM 보유 + 국고)까지 가까운 가격부터 채운다.
                  단계마다 기존 주문을 먼저 유지하고, 모자란 수량만 새 주문으로 낸다
         */
        MarketMakerOrderBlockReason sellReason = null;
        boolean sellStopped = false;

        List<PriceLevel> sellLevelList = sellLevels(
                snapshot.profile(), snapshot.netSoldQuantity(), snapshot.sellableQuantity());

        for (int index = 0; index < sellLevelList.size(); index++) {
            PriceLevel level = sellLevelList.get(index);
            long keptQuantity = keepExistingOrders(snapshot, OrderSide.SELL, level, Long.MAX_VALUE, keepOrderIdList)
                    .keptQuantity();

            // 이 단계에서 기존 주문으로 채우지 못한 수량 — 새 주문으로 낼 몫이다.
            long shortQuantity = level.quantity() - keptQuantity;
            if (shortQuantity == 0L) {
                continue;
            }

            // 가까운 쪽(하한 밖)이거나 첫 단계부터 상한 밖이면 새 게시가 막힌 것이다. 그 뒤 단계는 밴드 끝이다.
            if (level.pricePt() < snapshot.bandLowerPt() || level.pricePt() > snapshot.bandUpperPt()) {
                if (level.pricePt() < snapshot.bandLowerPt() || index == 0) {
                    sellReason = MarketMakerOrderBlockReason.PRICE_BAND_BLOCKED;
                }
                sellStopped = true;
                break;
            }

            newSellList.add(new PriceLevel(level.pricePt(), shortQuantity));
        }

        /*
            2단계: 매도 쪽이 비게 된 원인을 남긴다.
                  밴드에서 멈추지 않았다면 주식이 먼저 떨어진 것이다. 다음 한 주의 가격이 밴드 안일 때만 원인으로 남긴다
         */
        if (!sellStopped
                && askPricePt(snapshot.profile(), Math.addExact(snapshot.netSoldQuantity(), snapshot.sellableQuantity()))
                        <= snapshot.bandUpperPt()) {
            sellReason = MarketMakerOrderBlockReason.NO_SELL_INVENTORY;
        }

        /*
            3단계: 매수 단계를 채운다.
                  외부 주식 수까지, 수수료를 포함한 현금 한도 안에서 가까운 가격부터 채운다.
                  매수에 쓸 남은 현금에서 유지하는 기존 매수의 예약금과 새 매수의 비용을 차례로 뺀다
         */
        MarketMakerOrderBlockReason buyReason = null;
        boolean buyStopped = false;
        long budgetUnit = snapshot.cashUnit();

        List<PriceLevel> buyLevelList = buyLevels(
                snapshot.profile(), snapshot.netSoldQuantity(), snapshot.externalQuantity());

        for (int index = 0; index < buyLevelList.size(); index++) {
            PriceLevel level = buyLevelList.get(index);
            KeptQuotes keptQuotes = keepExistingOrders(snapshot, OrderSide.BUY, level, budgetUnit, keepOrderIdList);
            budgetUnit -= keptQuotes.reservedUnit();

            long shortQuantity = level.quantity() - keptQuotes.keptQuantity();
            if (shortQuantity == 0L) {
                continue;
            }

            // 매수는 매도와 방향이 반대다 — 가까운 쪽(상한 밖)이거나 첫 단계부터 하한 밖이면 새 게시가 막힌 것이다.
            if (level.pricePt() > snapshot.bandUpperPt() || level.pricePt() < snapshot.bandLowerPt()) {
                if (level.pricePt() > snapshot.bandUpperPt() || index == 0) {
                    buyReason = MarketMakerOrderBlockReason.PRICE_BAND_BLOCKED;
                }
                buyStopped = true;
                break;
            }

            // 남은 현금으로 살 수 있는 만큼만 새로 내고, 모자라면 이 방향을 멈춘다.
            long quantity = Math.min(shortQuantity, affordableQuantity(level.pricePt(), budgetUnit, snapshot.feeRateBp()));
            if (quantity > 0L) {
                newBuyList.add(new PriceLevel(level.pricePt(), quantity));
                budgetUnit -= buyCostUnit(level.pricePt(), quantity, snapshot.feeRateBp());
            }

            if (quantity < shortQuantity) {
                buyReason = MarketMakerOrderBlockReason.INSUFFICIENT_CASH;
                buyStopped = true;
                break;
            }
        }
        /*
            4단계: 매수 쪽이 비게 된 원인을 남긴다.
                  밴드·현금에서 멈추지 않았다면 외부 주식이 먼저 떨어진 것이다. 다음 한 주의 매수가가 밴드 안일 때만 원인으로 남긴다
         */
        if (!buyStopped) {
            // 외부 주식을 모두 되산 뒤 "다음 한 주"의 좌표 = N − 1 − 외부 주식 수.
            long nextBuyK = Math.subtractExact(
                    Math.subtractExact(snapshot.netSoldQuantity(), 1L),
                    snapshot.externalQuantity());

            if (askPricePt(snapshot.profile(), nextBuyK) - snapshot.profile().gapPt() >= snapshot.bandLowerPt()) {
                buyReason = MarketMakerOrderBlockReason.NO_EXTERNAL_SHARES;
            }
        }

        /*
            5단계: 유지하지 않은 기존 주문은 모두 취소 대상으로 묶어 계획을 돌려준다
         */
        List<Long> cancelOrderIdList = snapshot.restingQuoteList().stream()
                .map(ExistingOrder::orderId)
                .filter(orderId -> !keepOrderIdList.contains(orderId))
                .toList();

        return new OrderUpdatePlan(
                List.copyOf(keepOrderIdList),
                cancelOrderIdList,
                List.copyOf(newSellList),
                List.copyOf(newBuyList),
                sellReason,
                buyReason);
    }

    /**
     * 매수 한 주문의 예약 금액 = 지정가 × 수량(unit) + 올림 수수료. {@code OrderService}의 예약식과 같다.
     * <p>
     * 두 식이 다르면 계획상 살 수 있다고 본 주문이 실제 접수에서 잔고 부족으로 거절된다.
     * <b>호출하는 곳</b> — {@link #plan}(새 매수 비용 차감), {@link #affordableQuantity}.
     *
     * @param pricePt 지정가(pt)
     * @param quantity 수량
     * @param feeRateBp 수수료율(bp)
     * @return 예약 금액(unit)
     */
    public long buyCostUnit(long pricePt, long quantity, int feeRateBp) {
        long amountUnit = Money.ptToUnit(Math.multiplyExact(pricePt, quantity));
        return Math.addExact(amountUnit, Money.feeCeilUnit(amountUnit, feeRateBp));
    }

    /** 수수료를 포함해 {@code budgetUnit} 안에서 살 수 있는 최대 수량. 호출: {@link #plan}. */
    private long affordableQuantity(long pricePt, long budgetUnit, int feeRateBp) {
        if (budgetUnit <= 0L) {
            return 0L;
        }

        // 첫 추정 = 예산 ÷ (1주 가격 × (1 + 수수료율)). 수수료 올림은 아직 반영하지 않은 값이다.
        long quantity = Math.floorDiv(
                Math.multiplyExact(budgetUnit, BP_DENOMINATOR),
                Math.multiplyExact(Money.ptToUnit(pricePt), BP_DENOMINATOR + feeRateBp));

        // 올림 수수료 때문에 1unit 넘칠 수 있어 예산 안으로 들어올 때까지 줄인다.
        while (quantity > 0L && buyCostUnit(pricePt, quantity, feeRateBp) > budgetUnit) {
            quantity--;
        }

        return quantity;
    }

    /**
     * 한 단계에 속하는 기존 주문을 우선순위 순으로 유지한다. 호출: {@link #plan}.
     * <p>
     * 같은 방향·같은 가격·현재 수수료율의 주문만 후보다. 넣으면 단계 수량이나 현금 한도를 넘는 주문은 건너뛰고
     * 다음 주문을 본다 — 건너뛴 주문은 유지 목록에 들지 않아 {@link #plan} 끝에서 취소 대상이 된다.
     *
     * @param budgetUnit 매수 유지에 쓸 수 있는 남은 현금. 매도는 {@code Long.MAX_VALUE}
     */
    private KeptQuotes keepExistingOrders(OrderPlanInput snapshot, OrderSide side, PriceLevel level,
                                         long budgetUnit, List<Long> keepOrderIdList) {
        long keptQuantity = 0L;
        long reservedUnit = 0L;

        for (ExistingOrder quote : snapshot.restingQuoteList()) {
            // 같은 방향·같은 가격·현재 수수료율의 주문만 후보다.
            if (quote.side() != side || quote.pricePt() != level.pricePt() || !quote.currentFeeRate()) {
                continue;
            }

            // 넣으면 단계 수량이나 현금 한도를 넘는 주문은 건너뛰고 다음 주문을 본다.
            if (keptQuantity + quote.remainingQuantity() > level.quantity()
                    || reservedUnit + quote.reservedUnit() > budgetUnit) {
                continue;
            }

            keptQuantity += quote.remainingQuantity();
            reservedUnit += quote.reservedUnit();
            keepOrderIdList.add(quote.orderId());
        }

        return new KeptQuotes(keptQuantity, reservedUnit);
    }

    /** 블록 {@code b}의 하한 적용 전 가격 {@code P₀ + H + Δ × b}. */
    private long rawAskPricePt(PriceScheduleSettings profile, long block) {
        return Math.addExact(
                Math.addExact(profile.listingPricePt(), profile.halfSpreadPt()),
                Math.multiplyExact(profile.stepPt(), block));
    }

    /**
     * 가격이 하한 {@code G + 1}을 처음 넘는 블록 번호 {@code b* = floorDiv(G + 1 - P₀ - H, Δ) + 1}.
     * 호출: {@link #sellLevels}(N이 크게 음수라 하한에 걸린 블록들을 한 단계로 묶을 때 그 끝을 찾는다).
     */
    private long firstBlockAboveFloor(PriceScheduleSettings profile) {
        long floorGap = Math.subtractExact(
                Math.addExact(profile.gapPt(), 1L),
                Math.addExact(profile.listingPricePt(), profile.halfSpreadPt()));

        return Math.addExact(Math.floorDiv(floorGap, profile.stepPt()), 1L);
    }

    /** 한 단계에서 유지한 수량과 그 예약금. {@link #keepExistingOrders}가 돌려주고 {@link #plan}이 부족분·남은 현금 계산에 쓴다. */
    private record KeptQuotes(long keptQuantity, long reservedUnit) {
    }
}
