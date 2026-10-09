package com.dfkef.footballstock.bot.domain;

/**
 * 수량 기반 MM이 한쪽 호가를 끝까지 게시하지 못한 실제 원인.
 * <p>
 * 가격이 맞지 않아 기다리는 상태와 자산이 실제로 떨어진 상태를 구분하려고 둔다.
 * 원인이 없으면 {@code null}로 남기고, 일어나지 않은 원인을 추측해 기록하지 않는다.
 * <p>
 * <b>만드는 곳</b> — {@code MarketMakerOrderPlanCalculator.plan}(자산·밴드), {@code MarketMakerOrderManager}(비활성화).
 * <b>저장하는 곳</b> — {@code MarketMakerState}의 매도·매수 사유.
 * <b>읽는 곳</b> — 코드에서는 다시 읽지 않는다. MM 호가가 비었을 때 {@code mm_ladder_state}를 조회해 원인을 확인하는 진단값이다.
 */
public enum MarketMakerOrderBlockReason {
    /** 수수료를 포함한 MM 현금으로 다음 매수 단계를 다 채우지 못했다. 정하는 곳: {@code MarketMakerOrderPlanCalculator.plan}의 매수 루프. */
    INSUFFICIENT_CASH,

    /** MM 보유 주식과 국고 잔량을 모두 써서 다음 매도 단계를 채우지 못했다. */
    NO_SELL_INVENTORY,

    /** MM·국고 밖의 주식을 모두 받아 더 살 외부 주식이 없다. */
    NO_EXTERNAL_SHARES,

    /**
     * 현재 가격표의 가장 가까운 단계가 주문 접수 밴드 밖이라 새 주문을 낼 수 없다.
     * 먼 단계로 건너뛰거나 가격을 밴드 끝으로 옮기지 않고 그 방향을 멈춘다(BOT-DESIGN §7.2).
     */
    PRICE_BAND_BLOCKED,

    /** 종목 봇 강도가 OFF라 MM을 정지했다. */
    DISABLED,

    /** 정합화가 수렴하지 않아 명령 전체를 되돌렸다. 롤백되므로 로그에만 남는다. */
    ORDER_UPDATE_FAILED
}
