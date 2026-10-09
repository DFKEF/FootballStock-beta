package com.dfkef.footballstock.bot.domain;

import com.dfkef.footballstock.bot.dto.PanicData;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 경기별 첫 유효 평점과 사용한 계단. 주문 취소나 FT가 워터마크를 초기화하지 않는다 (테이블 {@code panic_bot_state}).
 * <p>
 * <b>왜 있나</b> — 평점 밸브는 "이 경기에서 이미 몇 계단을 주문했나"(워터마크)를 기준으로 새 계단만 주문한다(FORMULAS §6.1).
 * 이 값이 메모리에만 있으면 재기동 때 처음부터 다시 계단을 밟아 같은 평점에 중복 주문한다. 그래서 봇·경기마다 DB에 남긴다.
 * <p>
 * <b>바꾸는 곳</b> — {@code BotDecisionService.saveDecision}(전략이 돌려준 {@code PanicData.State}).
 * <b>읽는 곳</b> — {@code BotContextFactory.create}(이번 판단 경기의 상태 복구).
 */
@Entity
@IdClass(PanicBotStateId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PanicBotState {
    /** 패닉 봇 회원 ID. 복합 키의 앞부분. */
    @Id
    private Long botId;

    /** 내부 경기 ID. 경기가 바뀌면 새 행이라 워터마크가 새로 시작한다. */
    @Id
    private Long fixtureId;

    /** 담당 종목(선수) ID. */
    @Column(nullable = false)
    private long playerId;

    /** 이 경기의 첫 유효 평점을 이미 봤는지. 첫 평점은 기준만 세우고 주문하지 않는다. */
    @Column(nullable = false)
    private boolean baselineSeen;

    /** 마지막으로 본 유효 평점(×1,000). 평점 근거 주문의 유지 여부를 이 값으로 다시 본다. */
    private Integer lastRatingMilli;

    /**
     * 매수 평점 상한(워터마크, ×1,000). 지금까지 본 가장 높은 평점이다. 이보다 높아진 계단만 새로 매수한다.
     * <p>DB 칸 이름은 스키마의 예전 이름({@code buy_watermark_milli})이다.
     */
    @Column(name = "buy_watermark_milli", nullable = false)
    private int buyRatingUpperBoundMilli;

    /**
     * 매도 평점 하한(워터마크, ×1,000). 지금까지 본 가장 낮은 평점이다. 이보다 낮아진 계단만 새로 매도한다.
     * <p>DB 칸 이름은 스키마의 예전 이름({@code sell_watermark_milli})이다.
     */
    @Column(name = "sell_watermark_milli", nullable = false)
    private int sellRatingLowerBoundMilli;

    /** 이 경기에서 담당 선수가 뛴 팀의 외부 ID. 상대 팀 골 판정에 쓴다. */
    private Long externalTeamId;

    @Column(nullable = false)
    private Instant updatedAt;

    /** BotDecisionService가 첫 관측 상태를 저장할 때 사용한다. */
    public PanicBotState(long botId, long playerId, long fixtureId) {
        this.botId = botId;
        this.playerId = playerId;
        this.fixtureId = fixtureId;
    }

    /** 전략이 확정한 관측 기록을 저장한다. 호출: {@code BotDecisionService.saveDecision}. */
    public void record(PanicData.State state, Instant now) {
        baselineSeen = state.baselineSeen();
        lastRatingMilli = state.lastRatingMilli();
        buyRatingUpperBoundMilli = state.buyRatingUpperBoundMilli();
        sellRatingLowerBoundMilli = state.sellRatingLowerBoundMilli();
        externalTeamId = state.externalTeamId();
        updatedAt = now;
    }

    /** Factory가 경기·팀과 워터마크를 함께 복구한다. 호출: {@code BotContextFactory.create}(패닉 입력 조립). */
    public PanicData.State snapshot() {
        return new PanicData.State(
                fixtureId,
                baselineSeen,
                lastRatingMilli,
                buyRatingUpperBoundMilli,
                sellRatingLowerBoundMilli,
                externalTeamId);
    }
}
