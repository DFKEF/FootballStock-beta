package com.dfkef.footballstock.global.common;

/**
 * 통화 정밀도 유틸리티 (D22).
 * <p>
 * 모든 금액은 {@code long} 타입의 <b>unit</b>으로 다룬다 — {@code 1pt = 1,000 unit}.
 * 부동소수점은 쓰지 않는다: 반올림 위치가 경제 결과를 바꾸므로(수수료 올림·배당 내림)
 * 모든 나눗셈을 정수 연산으로 명시한다.
 * <p>
 * <b>쓰는 곳</b> — 돈을 다루는 서비스(주문·체결·배당·지갑·보유 평가)와 봇 전략.
 * 단위 변환({@code × 1,000}, {@code ÷ 10,000})은 이 클래스에 모은다(FORMULAS §0.2).
 */
public final class Money {

    /** pt와 내부 unit의 환율 — {@code 1pt = 1,000 unit}. */
    public static final long UNIT_PER_PT = 1_000L;

    /** basis point 분모 — {@code 100% = 10,000bp}. */
    private static final long BP_DENOMINATOR = 10_000L;

    /**
     * S 점수의 milli 스케일 분모.
     * <p>
     * 스탯 점수 S는 소수를 피하려고 {@code S × 1,000} 정수로 저장·전달한다:
     * <ul>
     *   <li>{@link com.dfkef.footballstock.player.domain.Player#getEs0BaselineMilli()}
     *   <li>{@code DividendPayout.statScoreMilli}
     * </ul>
     */
    private static final long MILLI = 1_000L;

    private Money() {
    }

    /**
     * pt 금액을 내부 unit으로 변환한다.
     * <p>
     * <b>쓰는 곳</b> — 가격(pt) × 수량으로 금액을 만들 때: 주문 예약({@code OrderService}), 체결 정산({@code TradeSettler}),
     * 봇 매수 수량 계산, 보유 평가({@code PortfolioValuationService}, {@code HoldingQueryService}), 가입 시드({@code AuthService}).
     *
     * @param pt 포인트 단위 금액
     * @return {@code pt × 1,000} unit
     */
    public static long ptToUnit(long pt) {
        return pt * UNIT_PER_PT;
    }

    /**
     * unit 금액을 pt로 변환하되 1pt 미만은 버린다(내림).
     * <p>
     * <b>쓰는 곳</b> — 저장값(unit)을 화면용 pt로 보여 줄 때: {@code WalletService}(잔액), {@code AccountTransactionService}(거래 내역).
     *
     * @param unit 내부 unit 금액
     * @return 내림한 pt 값
     */
    public static long unitToPtFloor(long unit) {
        return Math.floorDiv(unit, UNIT_PER_PT);
    }

    /**
     * 체결 수수료를 <b>올림</b>으로 계산한다 (D22).
     * <p>
     * {@code amountUnit × feeRateBp / 10,000}을 정수 올림 나눗셈({@link Math#ceilDiv})으로
     * 구해 부동소수점을 배제한다. 1 unit 미만의 잔차는 올림되어 수수료 소각 계좌(FEE_SINK)로 귀속된다.
     * <p>
     * <b>쓰는 곳</b> — 주문 접수 때 수수료까지 예약하고 취소 때 되돌리는 {@code OrderService}, 체결마다 실제 수수료를 떼는
     * {@code TradeSettler}, 수수료를 포함해 살 수 있는 수량을 재는 봇 전략.
     *
     * @param amountUnit 수수료 부과 대상 금액(unit). 음수가 아니어야 한다
     * @param feeRateBp  수수료율(basis point). {@code 0.25% = 25}
     * @return 올림한 수수료(unit)
     */
    public static long feeCeilUnit(long amountUnit, int feeRateBp) {
        if(amountUnit < 0) {throw new IllegalArgumentException("amountUnit < 0");}
        return Math.ceilDiv(amountUnit * feeRateBp, BP_DENOMINATOR);
    }

    /**
     * 주당 배당을 <b>내림</b>으로 계산한다 (D22 — 선수·경기당 1회 확정 후 보유량에 곱한다).
     * <p>
     * 스탯 점수 S는 milli 스케일({@code S × 1,000}), 배당 단가 D는 unit이므로 둘을 곱하면
     * milli-unit이 된다. <br>이를 {@code 1,000}으로 내림 나눗셈({@link Math#floorDiv})해 unit으로 확정한다.
     * <p>
     * 예) 홀란드 {@code S = 30.6} ({@code statScoreMilli = 30600}), {@code D = 4.0pt} ({@code dividendUnit = 4000})
     * → {@code 30600 × 4000 / 1000 = 122,400 unit = 122.4pt}.
     * <p>
     * <b>쓰는 곳</b> — {@code DividendService.settle}. 이때 첫 인자에는 S에 경기 난이도 w를 이미 곱한 값을 넘긴다
     * (주당 배당 = S × D × w).
     *
     * @param statScoreMilli 스탯 점수 S의 milli 스케일 값 ({@code S × 1,000})
     * @param dividendUnit   배당 단가 D(unit). 상장 시 확정 후 갱신 금지 (D3, D11)
     * @return 내림한 주당 배당(unit)
     */
    public static long dividendPerShareFloorUnit(long statScoreMilli, long dividendUnit) {
        return Math.floorDiv(statScoreMilli * dividendUnit, MILLI);
    }
}
