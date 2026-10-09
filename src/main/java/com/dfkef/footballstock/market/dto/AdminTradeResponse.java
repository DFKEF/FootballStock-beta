package com.dfkef.footballstock.market.dto;

import java.time.Instant;
import java.util.List;

/** 관리자 체결 조회 응답. 가격은 pt이고 회원·주문은 기존 ID로 식별한다. 만드는 곳: {@code MarketQueryService.getAdminTrades}. */
public final class AdminTradeResponse {
    private AdminTradeResponse() {
    }

    /** 체결 페이지와 전체 건수. */
    public record Trades(
            List<Trade> content,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {
    }

    /** 체결 한 건의 종목·주문·참여 회원·가격·수량·실행 시각. */
    public record Trade(
            long id,
            long playerId,
            Long buyOrderId,
            Long sellOrderId,
            long buyerId,
            long sellerId,
            long pricePt,
            long quantity,
            Instant executedAt
    ) {
    }
}
