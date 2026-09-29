package com.dfkef.footballstock.economy.dto;

import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;

/**
 * 거래 기록 한 줄의 명세 — {@code AccountTransactionService.record}에 넘기는 입력.
 * <p>
 * <b>만드는 곳</b> — 돈·주식을 옮기는 서비스: {@code TradeSettler}(체결), {@code DividendService}(배당),
 * {@code AuthService}(가입 시드), {@code ListingService}(주식 발행), {@code BotProvisioningService}(봇 주식·현금).
 * 한 번의 {@code record} 호출에 넘긴 줄들이 한 사건(같은 groupId)이 되고, 그 줄들의 현금 합·주식 합은 각각 0이어야 한다.
 * <p>
 * {@code reason}이 묶음이 아니라 줄에 있는 이유: 체결 한 건 안에 TRADE 줄과 FEE 줄이 섞이기 때문이다.
 *
 * @param reason 이 줄의 사건 종류
 * @param accountType 어느 계좌의 변동인가 — {@code USER}면 {@code member}가 있어야 한다
 * @param member 회원 계좌면 회원 참조, 시스템 계좌면 {@code null}
 * @param player 특정 선수와 관련된 줄이면 선수 참조(주식이 움직이면 반드시 필요), 아니면 {@code null}
 * @param cashDelta 현금 증감(unit). 들어오면 양수, 나가면 음수
 * @param shareDelta 주식 증감(주)
 */
public record EntryLine(TransactionReason reason, AccountType accountType, Member member, Player player,
                        long cashDelta, long shareDelta) {
}
