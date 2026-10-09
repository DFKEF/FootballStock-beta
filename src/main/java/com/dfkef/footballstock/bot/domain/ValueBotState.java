package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.dto.ValueForecastData.Forecast;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * Value 봇별 전망 추적 상태 (테이블 {@code value_bot_state}).
 * <p>
 * 이 봇이 마지막으로 반영한 전망(p·q·μ·F·반영 경기 수)과 BUY 잠금을 보존해,
 * 서로 다른 새 FT 경기와 같은 경기의 정정을 구분하고 재시작 뒤에도 같은 판단을 잇는다.
 * <p>
 * <b>왜 있나</b> — 전망 자체는 매 틱 관측을 처음부터 다시 접어 만든다({@code ValueForecastCalculator.fold}).
 * 그래서 "직전 틱에 본 전망"을 따로 남겨 두지 않으면 새 경기인지 정정인지, BUY를 잠가야 하는지 판단할 수 없다.
 * <p>
 * <b>만드는 곳·바꾸는 곳</b> — {@code ValueTradingCycleService}(선수 락 아래).
 * {@link #holdReason}은 코드에서 다시 읽지 않고, 주문이 나가지 않은 이유를 DB에서 확인하는 진단값이다.
 */
@Entity
@Table(name = "value_bot_state")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ValueBotState {

    /** Value 봇 회원 ID. 봇 하나는 종목 하나만 맡으므로 이 값이 키다. */
    @Id
    private Long botId;

    /** 이 봇이 맡은 종목(선수) ID. */
    @Column(nullable = false)
    private long playerId;

    /** 마지막으로 반영한 전망의 서로 다른 FT 경기 수. */
    @Column(nullable = false)
    private int observedFixtureCount;

    /** 마지막으로 반영한 전망의 시간순 마지막 경기 ID. */
    private Long lastFixtureId;

    /** 현재 반영한 p(ppm). */
    @Column(nullable = false)
    private long participationPpm;

    /** 현재 반영한 q(주당 unit). */
    @Column(nullable = false)
    private long playingDividendUnit;

    /** 현재 반영한 μ(주당 unit). */
    @Column(nullable = false)
    private long expectedDividendUnit;

    /** 현재 반영한 평가가 F(pt). 정정도 여기에 반영한다. */
    @Column(nullable = false)
    private long fairValuePt;

    /** 직전 경기 전망의 F(pt) — 새 경기의 BUY 잠금·정정의 잠금 강화 기준. */
    @Column(nullable = false)
    private long previousFixtureFairValuePt;

    /** 하향된 전망에서 새 BUY를 막는 잠금. */
    @Column(nullable = false)
    private boolean buyLocked;

    /** 이번 판단에서 주문하지 않은 이유. 없으면 {@code null}. */
    @Column(length = 40)
    private String holdReason;

    /** 전망이나 보류 이유를 마지막으로 기록한 시각. */
    @Column(nullable = false)
    private Instant updatedAt;

    /**
     * 처음 판단하는 봇의 상태를 현재 전망으로 만든다. 잠금 없이 시작한다.
     * <p>
     * 직전 경기 F도 현재 F로 두므로, 첫 판단은 새 경기나 정정으로 보지 않는다.
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.evaluate}(이 봇의 상태 행이 아직 없을 때. OFF·기준값 부족 경로 포함).
     *
     * @param botId Value 봇 회원 ID
     * @param playerId 종목 ID
     * @param forecast 현재 전망
     * @param now 생성 시각
     * @return 새 상태
     */
    public static ValueBotState create(long botId, long playerId, Forecast forecast, Instant now) {
        ValueBotState state = new ValueBotState();
        state.botId = botId;
        state.playerId = playerId;
        state.observedFixtureCount = forecast.observedFixtureCount();
        state.previousFixtureFairValuePt = forecast.fairValuePt();
        state.recordForecast(forecast, now);
        return state;
    }

    /**
     * 새 전망을 반영하고 무엇이 바뀌었는지 돌려준다.
     * <ul>
     *   <li>반영 경기 수가 늘면 서로 다른 새 경기다. 직전 F보다 낮아졌으면 BUY를 잠그고, 낮아지지 않았으면 푼다.</li>
     *   <li>경기 수가 같거나 줄었는데 F가 달라졌으면 정정이다. 직전 경기 F보다 낮으면 잠그되 정정만으로 풀지 않는다.</li>
     * </ul>
     * 어느 경우든 마지막에 현재 전망 값을 이 행에 덮어쓴다.
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.evaluate} 3단계. 돌려준 값으로 주문 취소·회차 종료를 정한다.
     *
     * @param forecast 주문 판단에 쓸 수 있는 현재 전망
     * @param now 반영 시각
     * @return 변화 종류
     */
    public ForecastChange applyForecast(Forecast forecast, Instant now) {
        ForecastChange change;
        if (forecast.observedFixtureCount() > observedFixtureCount) {
            // 지금까지의 F가 "직전 경기 전망"이 되고, 새 F가 그보다 낮으면 BUY를 잠근다.
            this.previousFixtureFairValuePt = fairValuePt;
            this.buyLocked = forecast.fairValuePt() < previousFixtureFairValuePt;
            change = ForecastChange.NEW_FIXTURE;
        } else if (forecast.fairValuePt() != fairValuePt || forecast.observedFixtureCount() != observedFixtureCount) {
            // 정정은 직전 경기 F를 옮기지 않는다. 잠금을 걸 수만 있고 풀지는 않는다.
            if (forecast.fairValuePt() < previousFixtureFairValuePt) {
                this.buyLocked = true;
            }
            change = ForecastChange.CORRECTION;
        } else {
            change = ForecastChange.NONE;
        }
        this.observedFixtureCount = forecast.observedFixtureCount();
        recordForecast(forecast, now);
        return change;
    }

    /**
     * 이번 판단에서 주문하지 않은 이유를 남긴다. {@code null}이면 이유 없음.
     * <p>
     * 값 예: {@code DISABLED}, {@code INSUFFICIENT_BASELINE}, {@code BUY_LOCKED}, {@code BUY_PRICE_BAND},
     * {@code BUY_BUDGET_TOO_SMALL}, {@code SELL_PRICE_BAND}, 주문 거절 때의 {@code ErrorCode} 이름.
     * <b>호출하는 곳</b> — {@code ValueTradingCycleService.finish}(판단 마지막, 사후 MM 정합화 뒤).
     *
     * @param holdReason 보류 이유
     * @param now 기록 시각
     */
    public void recordHold(String holdReason, Instant now) {
        this.holdReason = holdReason;
        this.updatedAt = now;
    }

    /** 전망 값(p·q·μ·F·마지막 경기)을 덮어쓴다. 반영 경기 수와 직전 경기 F는 호출부가 먼저 정한다. 호출: {@link #create}, {@link #applyForecast}. */
    private void recordForecast(Forecast forecast, Instant now) {
        this.lastFixtureId = forecast.lastFixtureId();
        this.participationPpm = forecast.participationPpm();
        this.playingDividendUnit = forecast.playingDividendUnit();
        this.expectedDividendUnit = forecast.expectedDividendUnit();
        this.fairValuePt = forecast.fairValuePt();
        this.updatedAt = now;
    }

    /**
     * 전망 반영 결과.
     * <ul>
     *   <li>{@code NONE} — 전망이 그대로다. 기존 주문·회차를 유지한다</li>
     *   <li>{@code NEW_FIXTURE} — 서로 다른 새 FT가 들어왔다. 주문을 취소하고 열린 회차를 닫는다</li>
     *   <li>{@code CORRECTION} — 같은 경기의 정정이다. 주문만 취소하고 남은 예산·목표로 다시 판단한다</li>
     * </ul>
     */
    public enum ForecastChange {
        NONE, NEW_FIXTURE, CORRECTION
    }
}
