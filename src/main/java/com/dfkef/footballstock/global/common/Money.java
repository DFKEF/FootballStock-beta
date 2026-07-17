package com.dfkef.footballstock.global.common;

/**
 * D22 통화 정밀도 — 1pt = 1,000 unit. 전 금액은 BIGINT(long) unit, 부동소수점 금지.
 * 반올림 규정: 주당 배당 = unit 내림, 수수료 = unit 올림, 잔차는 발생 계정 귀속.
 */
public final class Money {

    public static final long UNIT_PER_PT = 1_000L;

    private Money() {
    }

    public static long ptToUnit(long pt) {
        return pt * UNIT_PER_PT;
    }

    public static long unitToPtFloor(long unit) {
        return Math.floorDiv(unit, UNIT_PER_PT);
    }

    /** 수수료 = 올림 (D22). feeRateBp는 basis point (0.25% = 25bp). */
    public static long feeCeilUnit(long amountUnit, int feeRateBp) {
        // TODO Week 2: 올림 나눗셈 — 순수 함수라 첫 TDD 대상으로 적합 (§6.4 피라미드 ①)
        throw new UnsupportedOperationException("TODO Week 2");
    }

    /** 주당 배당 = 내림 (D22). 선수·경기당 1회 확정 후 × 보유량. */
    public static long dividendFloorUnit(long grossUnit) {
        // TODO Week 3
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
