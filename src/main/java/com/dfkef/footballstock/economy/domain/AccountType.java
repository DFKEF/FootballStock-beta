package com.dfkef.footballstock.economy.domain;

/**
 * 거래에 등장하는 계좌의 종류 (§4.3/D24).
 * <p>
 * 사람 계좌만으로는 짝이 안 맞는 사건(수수료·배당·시드머니)이 있어서 시스템 계좌를 둔다 —
 * 모든 사건은 "나간 계좌"와 "들어온 계좌"가 쌍을 이뤄야 하기 때문 ({@code Σ = 0}, D24).
 * <p>
 * 통화 지표는 세 개로 나눠 읽는다 — 하나로 합치면 서로 상쇄되어 안 보인다:
 * <ul>
 *   <li><b>시중 자금</b> = USER 현금 합 (유저·봇) — 인플레 체감의 대상
 *   <li><b>국고 격리액</b> = TREASURY 현금 — 시중에서 빠졌지만 소각은 아닌 돈
 *   <li><b>총 발행</b> = DIVIDEND_POOL·BONUS_POOL·LIQUIDITY_POOL 유출 누적,
 *       <b>총 소각</b> = FEE_SINK 유입 누적
 * </ul>
 */
public enum AccountType {
    /** 회원 계좌 — 사람 유저와 봇 모두. */
    USER,
    /**
     * 시스템 금고 계좌 — 상장 때 발행 주식 전량을 받고({@code SHARE_ISSUE}), 30%를 시장조성 봇에 넘긴다({@code IPO_ALLOC}).
     * 국고의 선수별 주식 잔액은 {@code Holding} 행 없이 이 계좌 거래 기록 합계로만 추적한다.
     */
    TREASURY,
    /** 수수료가 들어가 사라지는 계좌 — 여기 쌓인 만큼 돈이 소각된 것. 체결 때 {@code TradeSettler}가 기록한다. */
    FEE_SINK,
    /** 탈퇴 때 포기한 잔여 현금의 소각 계좌. 수수료와 구분한다. {@code AuthService.withdraw}가 기록하고, 재생 검사는 소각으로 센다. */
    WITHDRAWAL_SINK,
    /** 배당이 나오는 계좌 — 여기서 나간 만큼 돈이 새로 발행된 것. {@code DividendService.settle}이 기록한다. */
    DIVIDEND_POOL,
    /** 보너스가 나오는 발행처 계좌 — 가입 시드머니({@code SEED})도 여기서 나온다. */
    BONUS_POOL,
    /**
     * 시장조성 봇 운영자금(MM_FUNDING)과 방향성 전략봇 초기 현금(BOT_FUNDING)이
     * 나오는 계좌 — 역시 발행처 (BOT-DESIGN §4.1).
     * <p>
     * 국고(TREASURY)와 분리한 이유: 국고 잔고가 "주식 매도 대금 − 유동성 지원액"으로
     * 뭉개지면 둘 다 안 보인다. 전용 계좌로 두면 선수별 유동성 공급 비용을
     * {@code player} 컬럼 기준으로 그대로 집계할 수 있다.
     */
    LIQUIDITY_POOL,
    /**
     * 주식 발행의 상대 계좌 — 주식이 무에서 생길 때 {@code Σshare_delta = 0}을 맞춰 주는 짝.
     * 상장 때 {@code ListingService}가 이 계좌 −발행량, {@code TREASURY} +발행량으로 기록한다.
     */
    SHARE_ISSUER
}
