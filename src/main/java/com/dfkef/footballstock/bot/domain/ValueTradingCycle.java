package com.dfkef.footballstock.bot.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Value 봇·종목별 매매 회차 (테이블 {@code value_trading_cycle}).
 * <p>
 * 회차 ID를 {@code value_trading_cycle_order}로 주문에 연결하고, 접수 수량이 아니라 실제 체결 수량·금액만
 * 사용량으로 누적한다. 취소는 남은 예약만 풀 뿐 사용량을 되돌리지 않는다. 그래서 다음 틱·재시작·취소·
 * 설정 껐다 켜기가 새 예산이나 새 목표를 만들지 않는다.
 * <p>
 * <b>왜 있나</b> — 틱마다 "가용 현금의 10%"를 새로 계산하면 같은 저평가 구간에서 예산이 계속 새로 생긴다.
 * 회차를 행으로 남겨 한 번 연 예산·목표를 체결 기준으로만 소진하게 한다(BOT-DESIGN §7.3).
 * <p>
 * <b>만드는 곳</b> — {@code ValueTradingCycleService}(시작 조건 충족).
 * <b>바꾸는 곳</b> — {@code TradeSettler}(체결 사용량, 정산과 같은 트랜잭션), {@code ValueTradingCycleService}(중단·재개·종료).
 */
@Entity
@Table(name = "value_trading_cycle")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ValueTradingCycle {

    /** 회차 ID. {@code value_trading_cycle_order.cycle_id}가 이 값을 가리킨다. */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 회차를 연 Value 봇 회원 ID. */
    @Column(nullable = false)
    private long botId;

    /** 회차 대상 종목(선수) ID. */
    @Column(nullable = false)
    private long playerId;

    /** BUY·부분 매도·전량 매도. 여는 팩토리가 정하고 바뀌지 않는다. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ValueCycleType cycleType;

    /** 진행·중단·종료 상태. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ValueCycleStatus status;

    /** 회차를 연 전망의 반영 경기 수. 서로 다른 새 FT가 들어오면 이 회차는 닫힌다. */
    @Column(nullable = false)
    private int observedFixtureCount;

    /** 회차 시작 때의 평가가 F(pt). */
    @Column(nullable = false)
    private long startFairValuePt;

    /** BUY 회차 예산(unit) — 시작 가용 현금의 10%(LOW는 설정 비율을 곱함). 매도 회차는 0. */
    @Column(nullable = false)
    private long budgetUnit;

    /** BUY 회차의 실제 지출 = 체결 대금 + 매수 수수료(unit). */
    @Column(nullable = false)
    private long spentUnit;

    /** 매도 회차 목표 수량. BUY 회차는 0. */
    @Column(nullable = false)
    private long targetQuantity;

    /** 실제 체결 수량. */
    @Column(nullable = false)
    private long filledQuantity;

    /** 회차를 연 시각. */
    @Column(nullable = false)
    private Instant startedAt;

    /** 회차를 닫은 시각. 살아 있는 회차는 {@code null}. */
    private Instant closedAt;

    /** 종료 원인 ({@code PRICE_RETURNED}·{@code NEW_FORECAST}·{@code SUPERSEDED}·{@code RETIRED}). */
    @Column(length = 30)
    private String closeReason;

    /**
     * BUY 회차를 연다.
     * <p>
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.evaluate} 5단계(bestAsk ≤ 0.90F, 잠금 없음, 살 수 있는 수량 1주 이상).
     *
     * @param botId Value 봇 회원 ID
     * @param playerId 종목 ID
     * @param observedFixtureCount 현재 전망의 반영 경기 수
     * @param fairValuePt 시작 평가가 F
     * @param budgetUnit 회차 예산(unit)
     * @param startedAt 시작 시각
     * @return 열린 BUY 회차
     */
    public static ValueTradingCycle openBuy(long botId, long playerId, int observedFixtureCount, long fairValuePt,
                                            long budgetUnit, Instant startedAt) {
        ValueTradingCycle cycle = open(botId, playerId, ValueCycleType.BUY, observedFixtureCount, fairValuePt,
                startedAt);
        cycle.budgetUnit = budgetUnit;
        return cycle;
    }

    /**
     * 부분·전량 매도 회차를 연다.
     * <p>
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.evaluate} 5단계. 전량 매도는 열린 부분 매도 회차를 닫고 대신 연다.
     *
     * @param botId Value 봇 회원 ID
     * @param playerId 종목 ID
     * @param cycleType {@code PARTIAL_SELL} 또는 {@code FULL_SELL}
     * @param observedFixtureCount 현재 전망의 반영 경기 수
     * @param fairValuePt 시작 평가가 F
     * @param targetQuantity 목표 수량
     * @param startedAt 시작 시각
     * @return 열린 매도 회차
     */
    public static ValueTradingCycle openSell(long botId, long playerId, ValueCycleType cycleType,
                                             int observedFixtureCount, long fairValuePt, long targetQuantity,
                                             Instant startedAt) {
        if (cycleType == ValueCycleType.BUY) {
            throw new IllegalArgumentException("sell cycle type required");
        }
        ValueTradingCycle cycle = open(botId, playerId, cycleType, observedFixtureCount, fairValuePt, startedAt);
        cycle.targetQuantity = targetQuantity;
        return cycle;
    }

    /** 두 팩토리의 공통 부분 — OPEN 상태와 시작 전망 값을 채운다. 예산·목표는 호출한 팩토리가 채운다. */
    private static ValueTradingCycle open(long botId, long playerId, ValueCycleType cycleType,
                                          int observedFixtureCount, long fairValuePt, Instant startedAt) {
        ValueTradingCycle cycle = new ValueTradingCycle();
        cycle.botId = botId;
        cycle.playerId = playerId;
        cycle.cycleType = cycleType;
        cycle.status = ValueCycleStatus.OPEN;
        cycle.observedFixtureCount = observedFixtureCount;
        cycle.startFairValuePt = fairValuePt;
        cycle.startedAt = startedAt;
        return cycle;
    }

    /**
     * BUY 회차 주문의 실제 체결을 사용량에 더한다. <b>호출하는 곳</b> — {@code TradeSettler.settle}.
     *
     * @param quantity 체결 수량
     * @param costUnit 체결 대금 + 매수 수수료(unit)
     */
    public void recordBuyFill(long quantity, long costUnit) {
        this.filledQuantity = Math.addExact(filledQuantity, quantity);
        this.spentUnit = Math.addExact(spentUnit, costUnit);
    }

    /**
     * 매도 회차 주문의 실제 체결 수량을 더한다. <b>호출하는 곳</b> — {@code TradeSettler.settle}.
     *
     * @param quantity 체결 수량
     */
    public void recordSellFill(long quantity) {
        this.filledQuantity = Math.addExact(filledQuantity, quantity);
    }

    /**
     * 남은 BUY 예산 = 예산 − 실제 지출. 활성 주문 예약은 호출부가 따로 뺀다.
     * 호출: {@code ValueTradingCycleService.evaluate} 6단계(이 회차의 활성 주문이 없을 때만 잔여분을 주문한다).
     */
    public long remainingBudgetUnit() {
        return Math.max(0L, budgetUnit - spentUnit);
    }

    /**
     * 남은 매도 목표 = 목표 − 실제 체결. 활성 주문 잔량은 호출부가 따로 뺀다.
     * 호출: {@code ValueTradingCycleService.evaluate} 6단계(이 회차의 활성 주문이 없을 때만 잔여분을 주문한다).
     */
    public long remainingTargetQuantity() {
        return Math.max(0L, targetQuantity - filledQuantity);
    }

    /** Value 거래를 일시 중단한다. 사용량·예산·목표는 그대로다. 호출: {@code ValueTradingCycleService.evaluate}(봇 강도 OFF). */
    public void suspend() {
        if (status == ValueCycleStatus.OPEN) {
            this.status = ValueCycleStatus.SUSPENDED;
        }
    }

    /** 설정을 다시 켜 중단한 회차를 이어 간다. 새 예산·목표를 만들지 않는다. 호출: {@code ValueTradingCycleService.evaluate} 3단계. */
    public void resume() {
        if (status == ValueCycleStatus.SUSPENDED) {
            this.status = ValueCycleStatus.OPEN;
        }
    }

    /**
     * 회차를 닫는다. 남은 주문 취소는 호출부가 먼저 한다.
     * <p>
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService}: 새 FT({@code NEW_FORECAST}), 가격이 F로 복귀
     * ({@code PRICE_RETURNED}), 전량 매도로 승계({@code SUPERSEDED}), 봇 은퇴({@code RETIRED}).
     *
     * @param closeReason 종료 원인
     * @param closedAt 종료 시각
     */
    public void close(String closeReason, Instant closedAt) {
        this.status = ValueCycleStatus.CLOSED;
        this.closeReason = closeReason;
        this.closedAt = closedAt;
    }
}
