package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;

/**
 * 내부 선수와 API-Football 소속 팀을 연결해 경기 명단 생성 단계로 전달한다.
 *
 * @param playerId FootballStock 선수 ID
 * @param externalPlayerId API-Football 선수 ID
 * @param team 현재 소속으로 확정한 팀
 */
public record PlayerAssignment(
        long playerId,
        long externalPlayerId,
        TeamCandidate team
) {
}
