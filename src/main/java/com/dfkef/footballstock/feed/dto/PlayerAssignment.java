package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.feed.provider.dto.ApiFootballFixtureData.TeamCandidate;

/**
 * 내부 선수와 API-Football 소속 팀을 연결해 경기 명단 생성 단계로 전달한다.
 * <p>
 * <b>만드는 곳·쓰는 곳</b> — {@code APIbasedSyncService.synchronize} 안에서만 쓴다.
 * 3단계에서 선수별 현재 클럽을 확정해 만들고, 4단계(선수 프로필 갱신)와 5단계(팀별로 묶어 경기 명단 {@code RosterEntry} 생성)가 읽는다.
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
