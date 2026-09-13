package com.dfkef.footballstock.feed.dto;

import java.time.Instant;

/**
 * 소스가 무엇이든 경기는 이 모양으로 정규화된다.
 *
 * @param externalFixtureId 정본 경기 번호 — API-Football 번호 체계 (§5).
 *                          합성 경기(데모용)는 {@code SYN-} 접두사
 * @param competition       대회명 (예: {@code "Premier League"})
 * @param homeTeam          홈팀 이름
 * @param awayTeam          원정팀 이름
 * @param kickoffAt         킥오프 예정 시각
 * @param externalCompetitionId API-Football {@code league.id}. API만 채우고 수기·리플레이는 null
 * @param homeExternalTeamId    API-Football 홈팀 {@code team.id}. 수기·리플레이는 null
 * @param awayExternalTeamId    API-Football 원정팀 {@code team.id}. 수기·리플레이는 null
 */
public record FixtureDraft(
        String externalFixtureId,
        String competition,
        String homeTeam,
        String awayTeam,
        Instant kickoffAt,
        Long externalCompetitionId,
        Long homeExternalTeamId,
        Long awayExternalTeamId
) {
}
