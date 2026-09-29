package com.dfkef.footballstock.player.dto;

import com.dfkef.footballstock.player.domain.Player;
import java.time.Instant;

/**
 * 선수(종목) 조회 응답 — 주당가 옆에 시가총액(€M 환산)을 동급 노출한다 (§9.2).
 * <p>
 * <b>만드는 곳</b> — {@code PlayerService}(목록·상세). <b>쓰는 곳</b> — {@code GET /api/players}, {@code GET /api/players/{id}}.
 *
 * @param id 선수 ID
 * @param name 선수 이름
 * @param photoUrl 선수 사진 URL
 * @param team 현재 소속팀
 * @param teamLogoUrl 현재 소속팀 로고 URL. 팀 카탈로그에 없으면 {@code null}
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
        String teamLogoUrl,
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
    /** 전일 종가와 팀 로고를 조회하지 않는 보조 호출에서 상장가를 기준으로 응답을 만든다. */
    public static PlayerResponse toResponse(Player player, long currentPrice) {
        return toResponse(player, currentPrice, player.getListingPrice(), null);
    }

    /** 팀 로고를 조회하지 않는 호출자가 쓰는 기존 변환 경로. */
    public static PlayerResponse toResponse(
            Player player,
            long currentPrice,
            long previousClosePrice
    ) {
        return toResponse(player, currentPrice, previousClosePrice, null);
    }

    /**
     * 선수 엔티티와 현재가·전일 종가로 화면 지표를 계산해 응답을 만든다.
     *
     * @param player 선수
     * @param currentPrice 현재가(pt) — 최근 체결가, 없으면 상장가
     * @param previousClosePrice 전일 종가(pt) — 최근 확정 일봉 종가, 없으면 상장가
     * @param teamLogoUrl 현재 소속팀 로고 URL
     * @return 선수 조회 응답
     */
    public static PlayerResponse toResponse(
            Player player,
            long currentPrice,
            long previousClosePrice,
            String teamLogoUrl
    ) {
        long changePt = currentPrice - previousClosePrice;
        // 등락률(bp) = 차이 ÷ 전일 종가 × 10,000. 정수 나눗셈이라 0 방향으로 잘린다.
        long changeRateBp = changePt * 10_000 / previousClosePrice;
        // 시총(€M) = 현재가(pt) × 발행량 ÷ 1,000,000 — 상장가 = 몸값(€M)×100, 발행량 10,000주라 1pt ≒ €1로 읽힌다.
        long marketCap = Math.multiplyExact(currentPrice, player.getTotalShares()) / 1_000_000;
        // 기대 주당 배당(unit) = D × E[S]₀ — 기대만큼 뛰고 난이도가 중립(w=1)일 때 한 경기 배당.
        long expectedDividendPerShare = Math.multiplyExact(
                player.getDividendUnit(), player.getEs0BaselineMilli()) / 1_000;

        return new PlayerResponse(
                player.getId(),
                player.getName(),
                player.getPhotoUrl(),
                player.getTeam(),
                teamLogoUrl,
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

    /** 선수의 가장 가까운 예정 경기. */
    public record NextFixture(
            String competition,
            String side,
            String opponentTeam,
            Instant kickoffAt
    ) {
    }
}
