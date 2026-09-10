package com.dfkef.footballstock.economy.dto;

import java.time.Instant;

/**
 * 내 계좌 원장 한 행의 조회 응답.
 * <p>
 * 같은 경제 사건에서 만들어진 여러 원장 행은 {@code groupId}가 같다. 현금 증감은
 * 내부 저장 단위인 unit이 아니라 화면 표시 단위인 pt로 변환해서 전달한다.
 *
 * @param groupId 같은 경제 사건의 원장 행을 묶는 식별자
 * @param reason 현금·주식이 변한 이유({@code TRADE}, {@code FEE}, {@code DIVIDEND} 등)
 * @param cashDeltaPt 회원 현금의 증감(pt). 입금은 양수, 출금은 음수
 * @param shareDelta 회원 보유 주식의 증감 수량
 * @param playerId 선수와 관련된 사건의 선수 ID, 관련 선수가 없으면 {@code null}
 * @param createdAt 원장 행이 기록된 UTC 시각
 */
public record AccountTransactionResponse(
        String groupId,
        String reason,
        long cashDeltaPt,
        long shareDelta,
        Long playerId,
        Instant createdAt
) {
}
