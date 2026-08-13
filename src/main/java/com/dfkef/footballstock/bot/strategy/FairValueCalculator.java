package com.dfkef.footballstock.bot.strategy;

import org.springframework.stereotype.Component;

/**
 * 영구가치 근사로 공정가를 계산한다 (D12).
 * <p>
 * 공식: {@code 공정가 = 상장가 × E[s]} (단, {@code s = S / E[S]₀}, 상장 시점은 {@code 1.0}).
 * 유한 지평(한 시즌 합산)으로 계산하는 것은 금지한다 — 공정가가 상장가의 약 15%로
 * 붕괴해버린다 (§7.1 유도 참조).
 * <p>
 * 실적 투자자·공포형 봇이 공용으로 쓴다. 모멘텀 봇만 예외로, 공정가 대신
 * 체결가 추세를 본다.
 */
@Component
public class FairValueCalculator {

    /**
     * 공정가를 계산한다.
     * <p>
     * TODO 5단계: {@code 상장가 × E[s]}를 밀리 스케일 정수 연산으로 구현.
     *
     * @param listingPricePt   상장가(pt)
     * @param esRelativeMilli  상대 기대치 {@code s × 1,000} 고정 스케일 값
     * @return 공정가(pt)
     */
    public long fairPricePt(long listingPricePt, long esRelativeMilli) {
        return Math.floorDiv(Math.multiplyExact(listingPricePt, esRelativeMilli), 1_000L);
    }
}
