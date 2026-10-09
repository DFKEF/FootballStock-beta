package com.dfkef.footballstock.bot.strategy;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.dto.BotContext;
import com.dfkef.footballstock.bot.dto.BotDecisionData.Decision;
import com.dfkef.footballstock.bot.dto.OrderIntent;
import com.dfkef.footballstock.bot.service.MarketMakerOrderManager;
import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.bot.service.BotOrderService;
import com.dfkef.footballstock.player.domain.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * 시장조성 봇 (§7.2) — 최근 체결가(없으면 상장가) ±스프레드로 양방향 호가를
 * 내되, 재고·현금 한도에 걸리면 그쪽 수량을 줄이거나 생략한다.
 * <p>
 * <b>유동성을 "보증"하지 않고 "보완"한다</b> (D44). 보유 자산을 넘는 호가는 낼 수
 * 없다 — 5,030pt에 30주를 팔아 현금을 쥐어도 가격이 8,000pt로 오르면 같은 수량을
 * 되사기에 모자라므로, 그럴 땐 낼 수 있는 만큼만 낸다. 상장 직후에는 재고가
 * {@code targetInventory}와 같고 {@code maxInventory}보다 작아 양방향 호가를 낼 여지가 있다.
 * <p>
 * 초기 국고 물량은 30% 기준량의 절반이며 운영 현금은 {@code LIQUIDITY_POOL}에서 받는다
 * (§3.2). 그 자산과 거기서 나온 수익·배당은 개인 성과가 아니라 유동성 공급을
 * 위한 운영자산이므로 리더보드에서 제외된다 (D44).
 * <p>
 * 실적 투자자와 함께 사수 대상이다 — 이 봇이 없으면 호가창이 비어 체결 자체가
 * 일어나지 않는다.
 * <p>
 * 호가 공식·파라미터는 {@code BOT-DESIGN.md §2.4} 참조 (skew clamp, 수량 클램프).
 */
@Component
public class MarketMakerStrategy implements BotStrategy {

    // BotOrderService가 이 전략을 사용하므로, 엔진의 MM 진입 때 기존 지연 참조로 꺼낸다.
    private final ObjectProvider<BotOrderService> botOrderServiceProvider;
    private final MarketMakerOrderManager marketMakerOrderManager;

    /** 스프링이 쓰는 생성자. 수량 기반 MM 정합화에 필요한 의존성을 받는다. */
    @Autowired
    public MarketMakerStrategy(ObjectProvider<BotOrderService> botOrderServiceProvider,
                               MarketMakerOrderManager marketMakerOrderManager) {
        this.botOrderServiceProvider = botOrderServiceProvider;
        this.marketMakerOrderManager = marketMakerOrderManager;
    }

    /** 의존성 없이 {@code evaluate(ctx)} 순수 계산만 쓰는 생성자. 지속 주문 메서드를 부르면 NPE가 난다. */
    public MarketMakerStrategy() {
        this(null, null);
    }

    /** 종목에 수량 기반 MM 상태가 있으면 지속 호가 흐름을 쓴다. 없으면 기존 {@code evaluate(ctx)} 흐름이다. */
    @Override
    public boolean managesOrders(boolean hasLadderState, Forecast forecast) {
        return hasLadderState;
    }

    /**
     * MM 차례의 한 틱 — 선수 락을 잡는 {@code BotOrderService.manageMarketMakerOrders}로 정합화만 한다.
     * 외부 주문이 없어도 상장 직후·재시작·강도 전환·배당으로 바뀐 자산이 이 틱에 호가로 반영된다.
     */
    @Override
    public void manageOrders(BotConfig bot, Forecast forecast, long quantityPercent) {
        botOrderServiceProvider.getObject().manageMarketMakerOrders(bot.getPlayer().getId());
    }

    /**
     * 선수 락을 이미 잡은 호출부에서 MM 호가를 정합화한다. {@link MarketMakerOrderManager#manageOrders}로 넘긴다.
     * <b>호출하는 곳</b> — {@code BotOrderService}(명령 전·후), {@code ValueTradingCycleService}(판단 전·후).
     */
    public void manageOrders(Player player) {
        marketMakerOrderManager.manageOrders(player);
    }

    /**
     * 종목의 수량 기반 MM 회원 ID. 없으면 빈 값.
     * <b>호출하는 곳</b> — {@code BotOrderService.cancelActiveBotOrders}(강도 변경 때 MM 지속 호가를 일괄 취소에서 뺀다).
     */
    public Optional<Long> findMarketMakerId(long playerId) {
        return marketMakerOrderManager.findMarketMakerId(playerId);
    }

    /**
     * 기준가 ±halfSpread로 양방향 호가를 내되, 재고 치우침을 skew로 보정하고
     * 현금·재고 한도로 수량을 클램프한다.
     * <p>
     * 구현 순서:
     * <ol>
     *   <li>params에서 halfSpread, skewFactor, maxAbsSkew는 BotStrategy.rateBp로,
     *       quoteSize·targetInventory·maxInventory는 정수 그대로 읽고 허용 범위를
     *       검증한다.
     *   <li>기준가를 확인한다. ctx.referencePricePt()는 틱 스냅샷 그대로이며
     *       재조회하지 않는다. 0 이하면 호가를 지어내지 않고 빈 목록을 반환한다.
     *   <li>재고 치우침 skew를 구한다. rawSkew = (재고 − targetInventory) ×
     *       skewFactor ÷ maxInventory를 부호 대칭을 위해 0 방향으로 절단하고,
     *       ±maxAbsSkew로 한 번 더 자른다. 클램프가 없으면 밴드 밖 호가로 전부
     *       거절된다.
     *   <li>매수가 = 기준가×(1 − halfSpread − skew), 매도가 = 기준가×(1 + halfSpread
     *       − skew)를 각각 내림으로 계산한다. 내림으로 두 값이 같아지면 매도가를
     *       매수가 + 1pt로 벌린다.
     *   <li>수량을 클램프한다. 매수수량 = min(quoteSize, 현금으로 살 수 있는 수량(수수료
     *       포함), maxInventory − 재고). 매도수량 = min(quoteSize, 재고). 이는 "보증"이
     *       아니라 "보완"이라 자산을 넘는 호가는 내지 않는다.
     *   <li>수량이 0인 방향은 그 호가만 생략한다. BUY, SELL 순서로 최대 두 건을
     *       반환한다. 이벤트·평점·공정가는 읽지 않는다 — MM은 가격 방향 의견이 없다.
     * </ol>
     *
     * @param ctx 기준가·가용 현금·가용 재고·MM 파라미터가 담긴 봇 스냅샷
     * @return 매수 호가(있으면 먼저), 매도 호가(있으면 다음) 순서의 목록. 관망하면 빈 목록
     */
    @Override
    public Decision evaluate(BotContext ctx) {

        /*
            1단계: params에서 halfSpread, skewFactor, maxAbsSkew, quoteSize, 재고 한도를 읽는다.
                  호가 간격과 재고 편향 보정 폭, 한 호가에 낼 수량과 감당할 재고를 읽고 검증한다
         */
        JsonNode params = ctx.params();
        int halfSpreadBp = BotStrategy.rateBp(params, "halfSpread");
        int skewFactorBp = BotStrategy.rateBp(params, "skewFactor");
        int maxAbsSkewBp = BotStrategy.rateBp(params, "maxAbsSkew");
        long quoteSize = params.required("quoteSize").asLong();
        long targetInventory = params.required("targetInventory").asLong();
        long maxInventory = params.required("maxInventory").asLong();

        if (halfSpreadBp <= 0 || halfSpreadBp >= BotStrategy.BP_DENOMINATOR) {
            throw new IllegalArgumentException("halfSpread must be in (0, 1)");
        }
        if (quoteSize < 1L) {
            throw new IllegalArgumentException("quoteSize must be positive");
        }
        if (maxInventory < 1L) {
            throw new IllegalArgumentException("maxInventory must be positive");
        }
        if (targetInventory < 0L || targetInventory > maxInventory) {
            throw new IllegalArgumentException("targetInventory must be in [0, maxInventory]");
        }
        if (skewFactorBp < 0) {
            throw new IllegalArgumentException("skewFactor must not be negative");
        }
        if (maxAbsSkewBp < 0) {
            throw new IllegalArgumentException("maxAbsSkew must not be negative");
        }

        /*
            2단계: 기준가를 확인한다.
                  틱 안에서 모든 봇이 같은 값을 보도록 스냅샷 가격을 그대로 쓴다.
                  기준가를 알 수 없으면 호가를 지어내지 않고 관망한다.
         */
        long mid = ctx.referencePricePt();
        if (mid <= 0L) {
            return Decision.orders(List.of());
        }

        /*
            3단계: 재고 치우침 skew를 구한다.
                  재고가 목표에서 벗어난 만큼 호가를 기울여 저절로 되채우게 만든다.
         */
        long inventory = ctx.availableQuantity();
        long rawSkewBp = Math.multiplyExact(inventory - targetInventory, skewFactorBp) / maxInventory;
        long skewBp = Math.clamp(rawSkewBp, -maxAbsSkewBp, maxAbsSkewBp);

        /*
            4단계: 기준가 양쪽으로 halfSpread만큼 벌린 매수·매도 호가를 계산한다.
                  내림으로 두 값이 같아지면 1pt 벌려 둔다.
         */
        long buyPricePt = Math.floorDiv(
                Math.multiplyExact(mid, BotStrategy.BP_DENOMINATOR - halfSpreadBp - skewBp),
                BotStrategy.BP_DENOMINATOR);
        long sellPricePtFloor = Math.floorDiv(
                Math.multiplyExact(mid, BotStrategy.BP_DENOMINATOR + halfSpreadBp - skewBp),
                BotStrategy.BP_DENOMINATOR);
        long sellPricePt = Math.max(sellPricePtFloor, buyPricePt + 1L);

        /*
            5단계: 수량을 클램프한다.
                  가진 현금과 재고로 감당할 수 있는 만큼만 낸다.
         */
        // 수수료까지 낼 수 있는 최대 수량 = 가용 현금 × 10,000 ÷ (매수가(unit) × (10,000 + 수수료bp)).
        long affordableBuyQuantity = Math.floorDiv(
                Math.multiplyExact(ctx.availableBalanceUnit(), BotStrategy.BP_DENOMINATOR),
                Math.multiplyExact(Money.ptToUnit(buyPricePt), BotStrategy.BP_DENOMINATOR + ctx.feeRateBp()));
        long buyQuantity = Math.min(quoteSize, Math.min(affordableBuyQuantity, maxInventory - inventory));
        long sellQuantity = Math.min(quoteSize, inventory);

        /*
            6단계: 수량이 0인 방향은 그 호가만 생략한다.
                  한쪽이 막히면 자연히 단방향 호가가 된다.
         */
        List<OrderIntent> orderIntents = new ArrayList<>();
        if (buyQuantity > 0L) {
            orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.BUY, buyPricePt, buyQuantity));
        }
        if (sellQuantity > 0L) {
            orderIntents.add(new OrderIntent(ctx.playerId(), OrderSide.SELL, sellPricePt, sellQuantity));
        }

        return Decision.orders(orderIntents);
    }
}
