package com.dfkef.footballstock.economy.dto;

import java.time.Instant;
import java.util.List;

/** 관리자 경제 사건 영수증. 거래 기록 정밀도를 유지하기 위해 현금은 unit으로 반환한다. 만드는 곳: {@code AccountTransactionService.getReceipts}. */
public final class AdminReceiptResponse {
    private AdminReceiptResponse() {
    }

    /** 행 수가 아니라 경제 사건(groupId) 수를 기준으로 나눈 페이지. */
    public record Receipts(
            List<Receipt> content,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    /**
     * 경제 사건 전체 행과 검산 합계. 필터와 무관하게 해당 묶음의 모든 행을 포함한다.
     *
     * @param cashDeltaUnit 묶음 전체 현금 변동 합계(unit). 정상이면 0
     * @param shareDelta 묶음 전체 주식 변동 합계. 정상이면 0
     */
    public record Receipt(
            String groupId,
            Instant createdAt,
            Long refId,
            long cashDeltaUnit,
            long shareDelta,
            List<Line> lines
    ) {
    }

    /** 거래 기록 한 행. 시스템 계좌의 memberId와 종목 무관 사건의 playerId는 null이다. */
    public record Line(
            Long id,
            String accountType,
            Long memberId,
            Long playerId,
            String reason,
            long cashDeltaUnit,
            long shareDelta
    ) {
    }
}
