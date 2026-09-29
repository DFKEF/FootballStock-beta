package com.dfkef.footballstock.bot.strategy;

import org.springframework.stereotype.Component;

/**
 * 봇의 경기 관측과 기대치 EWMA 계산을 담당한다.
 * <p>
 * 모든 값은 ×1,000 정수이고 나눗셈은 내림이다.
 * <b>호출하는 곳</b> — {@code BotContextFactory.foldEsRelativeMilli}.
 */
@Component
public class BotExpectationCalculator {

    /**
     * 이번 경기의 가중 스탯을 상장 시점 기대치와 비교해 관측값을 계산한다.
     *
     * @param statScoreMilli 경기 스탯 점수 × 1,000
     * @param weightMilli 상대 난이도 가중치 × 1,000
     * @param es0Milli 상장 시점의 기준 기대치 × 1,000
     * @return 난이도를 반영한 관측값 × 1,000
     */
    public long observedSMilli(long statScoreMilli, long weightMilli, long es0Milli) {
        return Math.floorDiv(Math.multiplyExact(statScoreMilli, weightMilli), es0Milli);
    }

    /**
     * 기존 기대치에서 새 관측값 방향으로 {@code alphaBp} 비율만큼 이동한다.
     *
     * @param esMilli 기존 상대 기대치 × 1,000
     * @param sObsMilli 이번 경기 관측값 × 1,000
     * @param alphaBp 새 관측값 반영률. 10,000BP가 100%
     * @return 갱신된 상대 기대치 × 1,000
     */
    public long updateEsMilli(long esMilli, long sObsMilli, int alphaBp) {
        long surpriseMilli = Math.subtractExact(sObsMilli, esMilli);
        long adjustmentMilli = Math.floorDiv(Math.multiplyExact(surpriseMilli, alphaBp), 10_000L);

        return Math.addExact(esMilli, adjustmentMilli);
    }

    /**
     * 상대 기대치에 부상·복귀 같은 뉴스 계수를 곱한다.
     *
     * @param esMilli 뉴스 반영 전 상대 기대치 × 1,000
     * @param newsFactorMilli 뉴스 종류별 배율 × 1,000
     * @return 뉴스 반영 뒤 상대 기대치 × 1,000
     */
    public long applyNewsFactorMilli(long esMilli, long newsFactorMilli) {
        return Math.floorDiv(Math.multiplyExact(esMilli, newsFactorMilli), 1_000L);
    }
}
