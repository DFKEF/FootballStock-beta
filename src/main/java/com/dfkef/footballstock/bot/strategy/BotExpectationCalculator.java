package com.dfkef.footballstock.bot.strategy;

import org.springframework.stereotype.Component;

/** 봇의 경기 관측과 기대치 EWMA 계산을 담당한다. */
@Component
public class BotExpectationCalculator {

    /** 이번 경기의 배당 서프라이즈를 {@code × 1,000} 고정 스케일로 계산한다. */
    public long observedSMilli(long statScoreMilli, long weightMilli, long es0Milli) {
        return Math.floorDiv(Math.multiplyExact(statScoreMilli, weightMilli), es0Milli);
    }

    /** 기존 기대치에 새 관측값을 {@code alphaBp}만큼 반영한다. */
    public long updateEsMilli(long esMilli, long sObsMilli, int alphaBp) {
        long surpriseMilli = Math.subtractExact(sObsMilli, esMilli);
        long adjustmentMilli = Math.floorDiv(Math.multiplyExact(surpriseMilli, alphaBp), 10_000L);

        return Math.addExact(esMilli, adjustmentMilli);
    }

    /** 기대치에 뉴스계수를 적용해 {@code × 1,000} 고정 스케일로 환산한다. */
    public long applyNewsFactorMilli(long esMilli, long newsFactorMilli) {
        return Math.floorDiv(Math.multiplyExact(esMilli, newsFactorMilli), 1_000L);
    }
}
