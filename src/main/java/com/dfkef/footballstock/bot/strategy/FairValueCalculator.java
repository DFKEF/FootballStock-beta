package com.dfkef.footballstock.bot.strategy;

import org.springframework.stereotype.Component;

/**
 * 영구가치 근사로 공정가를 계산한다 (D12).
 * <p>
 * 공식: {@code 공정가 = 상장가 × E[s]} (단, {@code s = S / E[S]₀}, 상장 시점은 {@code 1.0}).
 * 유한 지평(한 시즌 합산)으로 계산하는 것은 금지한다 — 공정가가 상장가의 약 15%로
 * 붕괴해버린다 (§7.1 유도 참조).
 * <p>
 * 현재 코드에서 공정가를 쓰는 전략은 실적 투자자({@code ValueInvestorStrategy})뿐이다.
 * 공포형 봇은 이벤트·평점으로, 모멘텀 봇은 체결가 추세로, 시장조성 봇은 기준가 ± 스프레드로 주문한다.
 */
@Component
public class FairValueCalculator {

    /**
     * 공정가를 계산한다.
     * <p>
     * TODO 5단계: {@code 상장가 × E[s]}를 밀리 스케일 정수 연산으로 구현.
     * <p>
     * 계산은 {@code floor(상장가 × esRelativeMilli ÷ 1,000)}이다.
     * <b>호출하는 곳</b> — {@code ValueInvestorStrategy.evaluate}.
     *
     * @param listingPricePt   상장가(pt)
     * @param esRelativeMilli  상대 기대치 {@code s × 1,000} 고정 스케일 값
     * @return 공정가(pt)
     */
    public long fairPricePt(long listingPricePt, long esRelativeMilli) {
        return Math.floorDiv(Math.multiplyExact(listingPricePt, esRelativeMilli), 1_000L);
    }
}
