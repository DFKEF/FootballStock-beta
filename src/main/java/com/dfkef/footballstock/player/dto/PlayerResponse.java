package com.dfkef.footballstock.player.dto;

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
 * @param marketCapEurM 최근 체결가 기준 시가총액(백만 유로 환산)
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
        long marketCapEurM,
        String status
) {
}
