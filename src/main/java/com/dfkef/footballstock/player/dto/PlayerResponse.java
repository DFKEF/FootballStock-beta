package com.dfkef.footballstock.player.dto;

import com.dfkef.footballstock.player.domain.Player;

/**
 * 선수(종목) 조회 응답 — 주당가 옆에 시가총액(€M 환산)을 동급 노출한다 (§9.2).
 *
 * @param id 선수 ID
 * @param name 선수 이름
 * @param photoUrl 선수 사진 URL
 * @param team 현재 소속팀
 * @param position 표시용 포지션
 * @param listingPricePt 상장가(pt)
 * @param lastPricePt 최근 체결가(pt)
 * @param previousClosePt 전일 종가(pt). 확정 일봉이 없으면 상장가
 * @param changePt 전일 종가 대비 가격 차이(pt)
 * @param changeRateBp 전일 종가 대비 등락률(BP, 100BP = 1%)
 * @param marketCapEurM 최근 체결가 기준 시가총액(백만 유로 환산)
 * @param dividendUnit 상장 시 고정된 배당 단가(unit)
 * @param expectedDividendPerShareUnit E[S]₀ 기준 주당 기대 배당(unit)
 * @param status 선수 거래 상태
 */
public record PlayerResponse(
        long id,
        String name,
        String photoUrl,
        String team,
        String position,
        long listingPricePt,
        long lastPricePt,
        long previousClosePt,
        long changePt,
        long changeRateBp,
        long marketCapEurM,
        long dividendUnit,
        long expectedDividendPerShareUnit,
        String status
) {
    public static PlayerResponse toResponse(Player player, long currentPrice) {
        return toResponse(player, currentPrice, player.getListingPrice());
    }

    public static PlayerResponse toResponse(
            Player player,
            long currentPrice,
            long previousClosePrice
    ) {
        long changePt = currentPrice - previousClosePrice;
        long changeRateBp = changePt * 10_000 / previousClosePrice;
        long marketCap = Math.multiplyExact(currentPrice, player.getTotalShares()) / 1_000_000;
        long expectedDividendPerShare = Math.multiplyExact(
                player.getDividendUnit(), player.getEs0BaselineMilli()) / 1_000;

        return new PlayerResponse(
                player.getId(),
                player.getName(),
                player.getPhotoUrl(),
                player.getTeam(),
                player.getPosition(),
                player.getListingPrice(),
                currentPrice,
                previousClosePrice,
                changePt,
                changeRateBp,
                marketCap,
                player.getDividendUnit(),
                expectedDividendPerShare,
                player.getStatus().toString()
        );
    }
}
