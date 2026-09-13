package com.dfkef.footballstock.feed.provider.dto;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

/** ApiFootballFixtureProvider에서 사용하는 관련 데이터 묶음. */
public final class ApiFootballFixtureData {
    private ApiFootballFixtureData() {
    }

    /**
     * 선수 프로필과 함께 받은 소속 후보 팀 하나.
     *
     * @param externalTeamId API-Football 팀 번호
     * @param teamName 팀 이름
     * @param playerName 응답의 선수 이름
     * @param position 현재 후보 팀에서의 포지션
     * @param photoUrl 선수 사진 URL
     */
    public record TeamCandidate(
            long externalTeamId,
            String teamName,
            String playerName,
            String position,
            String photoUrl
    ) {
    }

    /**
     * 일정 동기화와 라이브 처리가 함께 사용하는 경기 응답 한 건.
     *
     * @param externalFixtureId API-Football 경기 번호
     * @param externalCompetitionId API-Football 대회 번호
     * @param competition 대회 이름
     * @param homeExternalTeamId 홈팀 번호
     * @param homeTeam 홈팀 이름
     * @param awayExternalTeamId 원정팀 번호
     * @param awayTeam 원정팀 이름
     * @param kickoffAt API가 현재 알려준 킥오프 시각
     * @param status 정규화한 경기 도메인 상태
     * @param eventListNode 같은 응답의 이벤트 배열
     * @param playerStatListNode 같은 응답의 선수 스탯 배열
     */
    public record FixtureSnapshot(
            String externalFixtureId,
            long externalCompetitionId,
            String competition,
            long homeExternalTeamId,
            String homeTeam,
            long awayExternalTeamId,
            String awayTeam,
            Instant kickoffAt,
            FixtureStatus status,
            JsonNode eventListNode,
            JsonNode playerStatListNode
    ) {
    }
}
