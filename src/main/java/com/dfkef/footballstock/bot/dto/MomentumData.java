package com.dfkef.footballstock.bot.dto;

import com.dfkef.footballstock.bot.domain.BotDecisionReason;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.time.Instant;
import java.util.List;

/**
 * 실제 닫힌 봉과 체결을 모멘텀 전략에 전달하고 판단 근거를 저장하는 record 묶음.
 * <p>
 * <b>만드는 곳</b> — {@code BotContextFactory.momentumInput}({@link Input}), {@code MomentumStrategy}({@link State}·{@link Basis}·{@link Pivot}).
 * <b>저장하는 곳</b> — {@code MomentumBotState}(상태), {@code BotOrderSignal.signalDataJson}(근거).
 */
public final class MomentumData {
    private MomentumData() {
    }

    /**
     * 실제 체결로 만들어진 닫힌 봉 하나. 굴곡은 종가만 본다.
     *
     * @param bucketStart UTC 봉 시작 시각
     * @param closePt 실제 마지막 체결 종가(pt)
     */
    public record Candle(Instant bucketStart, long closePt) {
    }

    /**
     * 경계 이탈 검사와 주문가 계산에 쓰는 체결 한 건.
     *
     * @param id 체결 ID
     * @param executedAt 실제 체결 시각
     * @param pricePt 체결가(pt)
     */
    public record TradePrice(long id, Instant executedAt, long pricePt) {
    }

    /**
     * 굴곡 하나 — 앞뒤 실제 2봉보다 종가가 엄격히 높거나(고점) 낮은(저점) 봉.
     *
     * @param bucketStart 후보 실제 봉 시각
     * @param closePt 종가(pt)
     * @param high 고점이면 참, 저점이면 거짓
     */
    public record Pivot(Instant bucketStart, long closePt, boolean high) {
    }

    /**
     * 원래 관찰 범위와 굴곡으로 고정한 주문 근거. 봉 삭제 후에는 같은 범위를 Trade로 재구성한다.
     * <p>
     * 나중에 같은 범위의 봉이 정정돼 굴곡 네 개가 달라지면 근거가 무효({@code BASIS_CORRECTED})가 된다.
     *
     * @param windowStart UTC 원래 관찰 시작
     * @param windowEnd UTC 마지막 닫힌 구간 종료
     *
     * @param interval 실제 봉 간격
     * @param pivots 시간순 확정 굴곡 네 개
     */
    public record Basis(
            Instant windowStart,
            Instant windowEnd,
            CandleInterval interval,
            List<Pivot> pivots
    ) {
        public Basis {
            pivots = List.copyOf(pivots);
        }
    }

    /**
     * BotDecisionService가 저장하고 Factory가 복구하는 봇·종목 판단 상태.
     *
     * @param direction 유효한 구조 방향
     * @param boundaryPt 유지 경계(pt)
     * @param boundaryAppliedTradeId 새 경계 적용 직전 마지막 체결 ID
     *
     * @param boundaryAppliedAt 경계를 적용한 시각
     * @param lastCheckedTradeId 마지막 검사 체결 ID
     *
     * @param invalidatedAt 마지막 이탈 시각
     * @param lastSignalKey 마지막 소비한 구조 식별자
     *
     * @param basis 원래 구조 근거
     * @param reason 자료 부족 또는 판단 상태 사유
     */
    public record State(
            OrderSide direction,
            long boundaryPt,
            Long boundaryAppliedTradeId,
            Instant boundaryAppliedAt,
            Long lastCheckedTradeId,
            Instant invalidatedAt,
            String lastSignalKey,
            Basis basis,
            BotDecisionReason reason
    ) {
    }

    /**
     * Factory가 DB 조회를 끝낸 뒤 전략에 전달하는 불변 입력. 전략은 DB·시계를 직접 읽지 않는다.
     *
     * @param now 판단 시각
     * @param windowStart 관찰 시작
     * @param windowEnd 마지막 닫힌 구간 종료
     *
     * @param interval 기간별 봉 간격
     * @param candles 실제 닫힌 봉(UTC 시간순)
     * @param trades 지난 확인 이후 모든 실제 체결(시각·ID순)
     * @param latestTrade 최근 실제 체결. 체결이 없으면 null
     *
     * @param state 저장된 판단
     * @param signals 기존 주문 근거·실제 주문 상태
     * @param retainedBasisCandles 원래 근거 범위의 재검증용 실제 봉. 신규 관찰에는 쓰지 않는다
     * @param allowNewOrders LOW 참여 틱의 신규 판단 허용 여부
     */
    public record Input(
            Instant now,
            Instant windowStart,
            Instant windowEnd,
            CandleInterval interval,
            List<Candle> candles,
            List<TradePrice> trades,
            TradePrice latestTrade,
            State state,
            List<BotDecisionData.SignalSnapshot> signals,
            List<Candle> retainedBasisCandles,
            boolean allowNewOrders
    ) {
    }
}
