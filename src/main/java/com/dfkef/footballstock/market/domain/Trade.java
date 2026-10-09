package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 체결 — 가격은 항상 maker(먼저 대기하던 주문)의 가격 (§4.2). 최근 체결가 = 시장 가격.
 * <p>
 * 차트 봉({@code PriceCandle})의 정본이며, 저장 뒤 가격·수량은 바꾸지 않는다.
 * <b>만드는 곳</b> — {@code MatchingEngine.match}(저장 직후 {@code TradeSettler}가 돈·주식을 정산).
 * <b>읽는 곳</b> — {@code OrderService}(가격 밴드 기준가), {@code PortfolioValuationService}·{@code HoldingQueryService}(평가 단가),
 * {@code PlayerService}(현재가), {@code BotContextFactory}(봇 기준가), {@code MarketQueryService}(최근 체결 목록), {@code CandleAggregator}(봉 집계).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Trade {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long playerId;

    @Column(nullable = false)
    private Long buyOrderId;

    @Column(nullable = false)
    private Long sellOrderId;

    @Column(nullable = false)
    private long price;

    @Column(nullable = false)
    private long quantity;

    @Column(nullable = false)
    private Long buyerId;

    @Column(nullable = false)
    private Long sellerId;

    /** 이 체결로 매도자 보유에서 덜어낸 평균 원가(unit). {@code TradeSettler}가 {@link #recordSellerCostBasis}로 채운다. 현재 운영 코드에서 읽는 곳은 없다. */
    @Column(nullable = false)
    private long sellerCostBasisUnit;

    /** 체결 시각(주입된 Clock). 봉 구간을 정하는 기준이다. */
    @Column(nullable = false)
    private Instant executedAt;

    @Builder
    private Trade(
            Long playerId, Long buyOrderId, Long sellOrderId,
            long price, long quantity,
            Long buyerId, Long sellerId,
            Instant executedAt) {
        this.playerId = playerId;
        this.buyOrderId = buyOrderId;
        this.sellOrderId = sellOrderId;
        this.price = price;
        this.quantity = quantity;
        this.buyerId = buyerId;
        this.sellerId = sellerId;
        this.executedAt = executedAt;
    }

    /**
     * 매도 체결로 보유량에서 차감된 평균 원가(unit)를 기록한다.
     * <p>
     * <b>호출하는 곳</b> — {@code TradeSettler.settle}({@code Holding.removeSold}가 돌려준 값).
     */
    public void recordSellerCostBasis(long sellerCostBasisUnit) {
        if (sellerCostBasisUnit < 0) {
            throw new IllegalArgumentException("seller cost basis must not be negative");
        }

        this.sellerCostBasisUnit = sellerCostBasisUnit;
    }
}
