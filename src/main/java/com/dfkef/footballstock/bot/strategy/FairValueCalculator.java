package com.dfkef.footballstock.bot.strategy;

import org.springframework.stereotype.Component;

/**
 * D12 영구가치 근사 — 공정가 = 상장가 × E[s]  (s = S/E[S]₀, 상장 시 1.0).
 * 유한 지평(한 시즌 합산) 금지 — 공정가가 상장가의 ~15%로 붕괴 (§7.1 유도 참조).
 * 실적·공포형 봇 공용. 모멘텀 봇만 예외 (공정가 대신 체결가 추세).
 */
@Component
public class FairValueCalculator {

    public long fairPricePt(long listingPricePt, long esRelativeMilli) {
        // TODO Week 3: 상장가 × E[s] (밀리 스케일 정수 연산)
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
