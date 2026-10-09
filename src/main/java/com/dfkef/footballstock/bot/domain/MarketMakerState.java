package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.dto.MarketMakerOrderPlanData.PriceScheduleSettings;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 수량 기반 MM 종목별 상태 (테이블 {@code mm_ladder_state}).
 * <p>
 * <b>왜 있나</b> — MM 가격표(FORMULAS §8)는 최근가가 아니라 순판매량 N을 좌표로 쓴다. 상장 때 고정한
 * P₀·Q·H·Δ와 지금까지의 N을 저장해 두어야 재시작 뒤에도 같은 가격표를 이어서 계산할 수 있다.
 * <p>
 * 이 행이 있는 종목은 지속 호가를 유지한다. 봇 강도를 OFF로 바꿔도 이 행과 {@code N}은 보존한다.
 * <p>
 * {@link #netSoldQuantity}(N)는 실제 MM 체결로만 바뀐다 — 매도 +수량, 매수 −수량. 초기 배분·국고 이관·
 * 주문 접수·취소는 N을 바꾸지 않는다. 음수도 허용한다.
 * <p>
 * <b>만드는 곳</b> — {@code BotSetupService.setupBots}(선수 상장).
 * <b>바꾸는 곳</b> — {@code TradeSettler}(N, 체결 정산과 같은 트랜잭션), {@code MarketMakerOrderManager}(공백 원인).
 * 모두 선수 행 락 아래에서 바꾼다.
 */
@Entity
@Table(name = "mm_ladder_state")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MarketMakerState {

    /** 종목(선수) ID — 종목당 MM 하나. */
    @Id
    private Long playerId;

    /** 이 종목 MM 봇의 회원 ID. 체결의 어느 쪽이 MM인지 가르는 기준이다. */
    @Column(nullable = false)
    private long marketMakerId;

    /** 가격표 최초 좌표 P₀(pt). 최근 체결로 다시 정하지 않는다. */
    @Column(nullable = false)
    private long listingPricePt;

    /** 한 가격 단계의 기본 수량 Q(주). */
    @Column(nullable = false)
    private long stepQuantity;

    /** 반스프레드 H(pt). */
    @Column(nullable = false)
    private long halfSpreadPt;

    /** 가격 단계 Δ(pt). */
    @Column(nullable = false)
    private long stepPt;

    /** 순판매량 N = 시장에 판 수량 − 시장에서 산 수량. */
    @Column(nullable = false)
    private long netSoldQuantity;

    /** 마지막 정합화에서 매도 호가를 끝까지 못 낸 원인. 없으면 {@code null}. */
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private MarketMakerOrderBlockReason sellReason;

    /** 마지막 정합화에서 매수 호가를 끝까지 못 낸 원인. 없으면 {@code null}. */
    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    private MarketMakerOrderBlockReason buyReason;

    /** 매도·매수 호가 사유를 마지막으로 기록한 시각. */
    private Instant quoteReasonUpdatedAt;

    /** 상장 때 이 행을 만든 시각. */
    @Column(nullable = false)
    private Instant createdAt;

    /**
     * MM 상태를 N=0으로 만든다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotSetupService.setupBots}(상장 트랜잭션 끝, MM 봇 회원을 저장한 뒤).
     *
     * @param playerId 종목 ID
     * @param marketMakerId MM 봇 회원 ID
     * @param priceScheduleSettings 상장가로 고정한 프로필
     * @param createdAt 생성 시각
     * @return N=0인 상태
     */
    public static MarketMakerState create(long playerId, long marketMakerId, PriceScheduleSettings priceScheduleSettings,
                                          Instant createdAt) {
        MarketMakerState state = new MarketMakerState();
        state.playerId = playerId;
        state.marketMakerId = marketMakerId;
        state.listingPricePt = priceScheduleSettings.listingPricePt();
        state.stepQuantity = priceScheduleSettings.stepQuantity();
        state.halfSpreadPt = priceScheduleSettings.halfSpreadPt();
        state.stepPt = priceScheduleSettings.stepPt();
        state.netSoldQuantity = 0L;
        state.createdAt = createdAt;
        return state;
    }

    /** 저장된 값으로 가격표 프로필을 복원한다. 호출: {@code MarketMakerOrderManager.snapshot}(정합화 계획 입력). */
    public PriceScheduleSettings priceScheduleSettings() {
        return new PriceScheduleSettings(listingPricePt, stepQuantity, halfSpreadPt, stepPt);
    }

    /**
     * MM이 시장에 판 체결을 N에 더한다. <b>호출하는 곳</b> — {@code TradeSettler.settle}.
     *
     * @param quantity 체결 수량
     */
    public void recordMarketSale(long quantity) {
        requirePositive(quantity);
        this.netSoldQuantity = Math.addExact(netSoldQuantity, quantity);
    }

    /**
     * MM이 시장에서 산 체결을 N에서 뺀다. <b>호출하는 곳</b> — {@code TradeSettler.settle}.
     *
     * @param quantity 체결 수량
     */
    public void recordMarketPurchase(long quantity) {
        requirePositive(quantity);
        this.netSoldQuantity = Math.subtractExact(netSoldQuantity, quantity);
    }

    /**
     * 정합화 결과의 공백 원인을 남긴다. <b>호출하는 곳</b> — {@code MarketMakerOrderManager}.
     *
     * @param sellReason 매도 공백 원인
     * @param buyReason 매수 공백 원인
     * @param quoteReasonUpdatedAt 호가 사유 기록 시각
     */
    public void recordOrderBlockReasons(MarketMakerOrderBlockReason sellReason, MarketMakerOrderBlockReason buyReason,
                                     Instant quoteReasonUpdatedAt) {
        this.sellReason = sellReason;
        this.buyReason = buyReason;
        this.quoteReasonUpdatedAt = quoteReasonUpdatedAt;
    }

    /** 체결 수량은 항상 양수다. 0이나 음수는 정산 오류이므로 N에 반영하기 전에 실패시킨다. */
    private static void requirePositive(long quantity) {
        if (quantity <= 0L) {
            throw new IllegalArgumentException("quantity must be positive");
        }
    }
}
