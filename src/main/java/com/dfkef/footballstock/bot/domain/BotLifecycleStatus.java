package com.dfkef.footballstock.bot.domain;

/**
 * 개별 봇의 생명주기 (D43 / SCENARIOS S13).
 * <p>
 * {@code Player.botIntensity}(종목 전체의 활동 강도)와 <b>직교한다</b> — 이쪽은
 * "이 봇 계정이 아직 도는가"이고, 저쪽은 "이 종목에서 봇을 얼마나 굴리는가"다.
 * <p>
 * <b>쓰는 곳</b> — {@code BotEngine}이 {@code ACTIVE}만 조회해 순회하고({@code BotConfigRepository.findAllByStatusOrderByBotIdAsc}),
 * {@code BotConfig.retire}가 {@code RETIRED}로 바꾼다.
 */
public enum BotLifecycleStatus {

    /** {@code BotEngine} 순회 대상. 담당 종목의 {@code BotIntensity} 정책을 적용받는다. */
    ACTIVE,

    /**
     * LOW 드레인으로 주문 취소 후 재고·예약이 모두 0이 된 봇.
     * <p>
     * 계좌·잔금·거래 기록은 보존하되(D43 — 계좌에 손대는 특수 경로 금지) 신규 주문은
     * 만들지 않고, 시중 자금 지표에서 제외한다(오점 대장 5번 — 안 도는 돈이 지표를
     * 흐리지 않게). HIGH의 재고 0은 은퇴가 아니라 매수 재개 상태이므로 자동 전환하지
     * 않는다 (S17).
     */
    RETIRED
}
