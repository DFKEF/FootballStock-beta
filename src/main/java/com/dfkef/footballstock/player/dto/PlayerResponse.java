package com.dfkef.footballstock.player.dto;

/** §9.2 표시 권장 — 주당가 옆에 시가총액(€M 환산)을 동급 노출 (시총 = 살아있는 몸값). */
public record PlayerResponse(
        long id,
        String name,
        String team,
        String position,
        long listingPricePt,
        long lastPricePt,
        long marketCapEurM,
        String status
) {
}
