package com.dfkef.footballstock.feed.dto;

import java.time.Instant;

/**
 * 소스가 무엇이든 경기는 이 모양으로 정규화된다.
 * <p>
 * <b>만드는 곳</b> — 관리자 수기 등록 요청 본문({@code ManualFixtureRegisterRequest}),
 * {@code ReplayBasedSyncService.prepareFromFixtureFile}(JSON 경기 메타), {@code APIbasedSyncService}(API 응답 {@code FixtureSnapshot}에서).
 * <b>쓰는 곳</b> — {@code FixtureSaveService.register}(경기 행 저장).
 * 수기는 대회 이름, API 원본 리플레이는 대회 번호로 지원 대회를 검증한다.
 *
 * @param externalFixtureId 정본 경기 번호 — API-Football 번호 체계 (§5).
 *                          합성 경기(데모용)는 {@code SYN-} 접두사
 * @param competition       대회명 (예: {@code "Premier League"})
 * @param homeTeam          홈팀 이름
 * @param awayTeam          원정팀 이름
 * @param kickoffAt         킥오프 예정 시각
 * @param externalCompetitionId API-Football {@code league.id}. API와 원본 리플레이가 채우고 수기는 null
 * @param homeExternalTeamId    API-Football 홈팀 {@code team.id}. API와 원본 리플레이가 채우고 수기는 null
 * @param awayExternalTeamId    API-Football 원정팀 {@code team.id}. API와 원본 리플레이가 채우고 수기는 null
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
