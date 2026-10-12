package com.dfkef.footballstock.feed.provider.dto;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.feed.provider.ApiFootballFixtureProvider;
import java.time.Instant;
import tools.jackson.databind.JsonNode;

/**
 * API-Football 조회 결과를 서비스로 넘길 때 쓰는 record 묶음. 인스턴스를 만들지 않는 이름공간 클래스다.
 * <p>
 * <b>만드는 곳</b> — {@link ApiFootballFixtureProvider}가 응답 JSON을 읽어 만든다.
 * <b>쓰는 곳</b> — {@code APIbasedSyncService}(소속 확인·일정 동기화), {@code LiveEventPollingScheduler}(라이브 폴링),
 * {@code FixtureSettlementService}(정산 직전 마지막 확인).
 */
public final class ApiFootballFixtureData {
    private ApiFootballFixtureData() {
    }

    /**
     * 선수 프로필과 함께 받은 소속 후보 팀 하나.
     * <p>
     * <b>만드는 곳</b> — {@code ApiFootballFixtureProvider.fetchCandidateTeams}({@code /players/squads}). 국가대표팀과 클럽팀이 함께 올 수 있다.
     * <b>쓰는 곳</b> — {@code ApiFootballListingDataProvider.fetchClubTeams}가 국가대표를 제외하고,
     * {@code APIbasedSyncService.synchronize}가 경기 일정과 무관하게 현재 클럽을 골라 {@code PlayerAssignment}에 담는다.
     *
     * @param externalTeamId API-Football 팀 번호
     * @param teamName 팀 이름
     * @param playerName 응답의 선수 이름. 누락이면 null이며 소속 선택에는 사용하지 않는다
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
     * <p>
     * <b>만드는 곳</b> — {@code ApiFootballFixtureProvider}의 {@code fetchUpcomingByTeam}·{@code fetchByIds}.
     * 상태·이벤트·선수 스탯이 한 응답에 함께 있어, 폴링과 마지막 확인은 같은 경기를 다시 호출하지 않고
     * {@code eventListNode}·{@code playerStatListNode}를 변환기에 그대로 넘긴다.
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
