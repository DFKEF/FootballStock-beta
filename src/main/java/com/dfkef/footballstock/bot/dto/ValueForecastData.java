package com.dfkef.footballstock.bot.dto;

import java.time.Instant;

/** Value 배당 전망 계산에 사용하는 record 묶음. */
public final class ValueForecastData {

    private ValueForecastData() {
    }

    /**
     * 검증된 FT 관측 하나 — {@code fixtureId + playerId}당 최신 최종본 한 건.
     * <p>
     * <b>만드는 곳</b> — {@code ValueTradingCycleService.toObservation}(스탯 행에서 S를 계산해 담는다).
     *
     * @param fixtureId 내부 경기 ID
     * @param kickoffAt 경기 순서를 정하는 킥오프 시각
     * @param minutes 출전 시간. 0이면 확정 결장
     * @param statScoreMilli 그 경기 S × 1,000
     */
    public record Observation(long fixtureId, Instant kickoffAt, int minutes, long statScoreMilli) {
    }

    /**
     * 접은 결과.
     * <p>
     * <b>쓰는 곳</b> — {@code BotEngine.tick}(봇별로 전략에 넘김), {@code ValueTradingCycleService.evaluate}(회차 판단),
     * {@code ValueBotState}(마지막 반영 전망 저장).
     *
     * @param ready 주문 판단에 쓸 수 있으면 참. 아니면 INSUFFICIENT_BASELINE
     * @param participationPpm p(ppm)
     * @param playingDividendUnit q(주당 unit)
     * @param expectedDividendUnit μ(주당 unit)
     * @param fairValuePt F(pt)
     * @param observedFixtureCount 반영한 서로 다른 경기 수
     * @param lastFixtureId 시간순 마지막 경기 ID
     */
    public record Forecast(boolean ready, long participationPpm, long playingDividendUnit,
                           long expectedDividendUnit, long fairValuePt, int observedFixtureCount,
                           Long lastFixtureId) {
        /** 기준값이 없어 주문 판단에 쓸 수 없는 전망. 값은 모두 0이고 반영 경기 수만 남긴다. 호출: {@code ValueForecastCalculator.fold}. */
        public static Forecast insufficient(int observedFixtureCount, Long lastFixtureId) {
            return new Forecast(false, 0L, 0L, 0L, 0L, observedFixtureCount, lastFixtureId);
        }
    }
}
