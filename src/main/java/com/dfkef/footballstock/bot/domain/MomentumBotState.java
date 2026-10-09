package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.dto.MomentumData;
import com.dfkef.footballstock.market.domain.OrderSide;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 모멘텀의 현재 경계·검사 체결·마지막 소비 구조. 주문 수명과 독립적으로 보존한다 (테이블 {@code momentum_bot_state}).
 * <p>
 * <b>왜 있나</b> — 모멘텀은 "지금 추세가 살아 있나"를 유지 경계(마지막 저점·고점)와 그 뒤의 모든 실제 체결로 판단한다.
 * 어디까지 체결을 검사했는지, 어떤 굴곡 구조를 이미 썼는지, 언제 이탈했는지를 남기지 않으면 재기동 뒤 같은 구조로
 * 다시 주문하거나 이탈한 판단이 되살아난다(BOT-DESIGN §2.2).
 * <p>
 * <b>바꾸는 곳</b> — {@code BotDecisionService.saveDecision}(전략이 돌려준 {@code MomentumData.State}를 그대로 저장).
 * <b>읽는 곳</b> — {@code BotContextFactory.momentumInput}(다음 판단의 입력으로 복구).
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MomentumBotState {
    /** 모멘텀 봇 회원 ID. 봇 하나는 종목 하나만 맡으므로 이 값이 키다. */
    @Id
    private Long botId;

    /** 담당 종목(선수) ID. */
    @Column(nullable = false)
    private long playerId;

    /** 살아 있는 구조 방향. 구조가 없거나 이탈했으면 {@code null}. */
    @Enumerated(EnumType.STRING)
    private OrderSide direction;

    /** 유지 경계(pt) — BUY는 마지막 저점, SELL은 마지막 고점. 체결가가 이 선을 넘어가면 판단이 끝난다. 구조가 없으면 0. */
    @Column(nullable = false)
    private long boundaryPt;

    /** 이 경계를 적용할 때의 마지막 체결 ID. 이보다 뒤의 체결에만 새 경계를 적용한다. */
    private Long boundaryAppliedTradeId;

    /** 이 경계를 적용한 시각. 체결 ID가 없을 때의 대체 기준이다. */
    private Instant boundaryAppliedAt;

    /** 경계 이탈 검사를 마친 마지막 체결 ID. 다음 판단은 이 뒤의 체결만 읽는다. */
    private Long lastCheckedTradeId;

    /** 마지막으로 판단이 끝난(이탈·정정) 시각. 재진입 구조는 이 뒤의 새 굴곡을 포함해야 한다. */
    private Instant invalidatedAt;

    /** 마지막으로 소비한 굴곡 구조의 근거 키. 같은 구조로 두 번 주문하지 않는다. */
    @Column(length = 191)
    private String lastSignalKey;

    /** 지금 경계를 만든 원래 근거({@code MomentumData.Basis}) JSON. 봉 정정 재검증에 쓴다. */
    @Column(columnDefinition = "json")
    private String basis;

    /** 이번 판단의 사유 — {@code VALID}, {@code INSUFFICIENT_CANDLES}, {@code BOUNDARY_CROSSED} 등. 진단용이다. */
    @Enumerated(EnumType.STRING)
    @Column(length = 80)
    private BotDecisionReason reason;

    @Column(nullable = false)
    private Instant updatedAt;

    /** BotDecisionService가 판단 상태를 처음 저장한다. */
    public MomentumBotState(long botId, long playerId) {
        this.botId = botId;
        this.playerId = playerId;
    }

    /**
     * 전략이 계산한 값만 반영하며 주문·예산을 다시 만들지 않는다.
     * <b>호출하는 곳</b> — {@code BotDecisionService.saveDecision}.
     *
     * @param basis {@code state.basis()}를 직렬화한 JSON
     */
    public void record(MomentumData.State state, String basis, Instant now) {
        direction = state.direction();
        boundaryPt = state.boundaryPt();
        boundaryAppliedTradeId = state.boundaryAppliedTradeId();
        boundaryAppliedAt = state.boundaryAppliedAt();
        lastCheckedTradeId = state.lastCheckedTradeId();
        invalidatedAt = state.invalidatedAt();
        lastSignalKey = state.lastSignalKey();
        this.basis = basis;
        reason = state.reason();
        updatedAt = now;
    }

    /**
     * Factory가 저장한 원래 근거를 역직렬화한 뒤 전략 입력을 복구한다.
     * <b>호출하는 곳</b> — {@code BotContextFactory.momentumInput}.
     *
     * @param basis 저장된 {@code basis} JSON을 읽은 값. 저장된 근거가 없으면 {@code null}
     */
    public MomentumData.State snapshot(MomentumData.Basis basis) {
        return new MomentumData.State(
                direction,
                boundaryPt,
                boundaryAppliedTradeId,
                boundaryAppliedAt,
                lastCheckedTradeId,
                invalidatedAt,
                lastSignalKey,
                basis,
                reason);
    }
}
