package com.dfkef.footballstock.economy.domain;

/**
 * 거래 기록 한 줄이 "왜" 생겼는지 — 모든 돈·주식 이동에는 이유가 붙는다.
 * <ul>
 *   <li>{@code TRADE} — 체결 대금·주식 이동({@code TradeSettler})
 *   <li>{@code FEE} — 체결 수수료. 매수자·매도자에서 빠져 {@code FEE_SINK}로 들어간다({@code TradeSettler})
 *   <li>{@code DIVIDEND} — 경기 배당. {@code DIVIDEND_POOL}에서 발행된다({@code DividendService})
 *   <li>{@code SEED} — 가입 시드머니. {@code BONUS_POOL}에서 나온다({@code AuthService})
 *   <li>{@code DAILY_BONUS} — 저자산 충전 보너스(D25). 리더보드는 SEED와 함께 "외부 지급"으로 빼고 계산한다
 *   <li>{@code SHARE_ISSUE} — 상장 때 주식 발행 {@code SHARE_ISSUER → TREASURY}({@code ListingService})
 *   <li>{@code IPO_ALLOC} — 상장 때 국고 주식을 시장조성 봇에 배정({@code BotSetupService})
 *   <li>{@code BOT_IPO_ALLOC} — 상장 때 국고 주식을 방향성 봇에 배정({@code BotSetupService})
 *   <li>{@code MM_FUNDING} — 시장조성 봇 운영 현금. {@code LIQUIDITY_POOL}에서({@code BotSetupService})
 *   <li>{@code BOT_FUNDING} — 방향성 봇 초기 현금. {@code LIQUIDITY_POOL}에서({@code BotSetupService})
 *   <li>{@code MM_REPLENISH} — 수량 기반 MM의 운영 재고 부족분을 국고에서 받는 이관. 발행·체결이 아니다({@code MarketMakerOrderManager})
 * </ul>
 * 한 사건(groupId) 안에 여러 이유가 섞일 수 있어(체결 = TRADE + FEE) 그룹이 아니라 행마다 적는다.
 */
public enum TransactionReason {
    TRADE, FEE, DIVIDEND, SEED, DAILY_BONUS, SHARE_ISSUE, IPO_ALLOC, BOT_IPO_ALLOC, MM_FUNDING, BOT_FUNDING,
    MM_REPLENISH,
    /** 회원 탈퇴로 남은 현금을 소멸시킨 기록. 회원 계좌 → {@code WITHDRAWAL_SINK}. 기록하는 곳: {@code AuthService.withdraw}. */
    ACCOUNT_WITHDRAWAL
}
