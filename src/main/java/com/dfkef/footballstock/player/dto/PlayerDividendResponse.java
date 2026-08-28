package com.dfkef.footballstock.player.dto;

import java.time.Instant;

/**
 * 선수의 한 경기 확정 배당 응답.
 *
 * @param fixtureId 경기 ID
 * @param competition 대회 이름
 * @param homeTeam 홈팀 이름
 * @param awayTeam 원정팀 이름
 * @param kickoffAt 경기 시작 시각
 * @param statScoreMilli 배당 계산에 사용한 경기 점수(×1,000)
 * @param perShareAmountUnit 주당 확정 배당(unit)
 * @param settledAt 배당 확정 시각
 */
public record PlayerDividendResponse(
        long fixtureId,
        String competition,
        String homeTeam,
        String awayTeam,
        Instant kickoffAt,
        long statScoreMilli,
        long perShareAmountUnit,
        Instant settledAt
) {
}
