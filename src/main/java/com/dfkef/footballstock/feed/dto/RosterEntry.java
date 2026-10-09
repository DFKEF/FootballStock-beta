package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.player.domain.MatchSide;

/**
 * 소스가 무엇이든 명단은 이 모양으로 정규화된다.
 * <p>
 * <b>만드는 곳</b> — {@code APIbasedSyncService}(현재 소속과 일정 대조, 관리자 초기 명단),
 * {@code ReplayBasedSyncService.prepareFromFixtureFile}(JSON {@code stats}), 관리자 명단 입력 요청 본문({@code AdminManualFeedController.registerFixtureRoster}).
 * <b>쓰는 곳</b> — {@code FixtureRosterService}가 상장 선수로 바꿔 {@code FixtureListedPlayer} 행으로 저장한다.
 * 수기 입력({@code registerManual})은 {@code externalTeamId}를 쓰지 않고 {@code teamSide}에 맞는 경기의 팀 번호를 저장한다.
 *
 * @param externalPlayerId provider 쪽 선수 번호
 * @param externalTeamId   그 경기 당시 소속 팀의 provider 번호
 * @param teamSide         그 경기에서 뛰는 쪽 — 배당의 홈·원정 {@code w} 선택 근거
 */
public record RosterEntry(
        long externalPlayerId,
        long externalTeamId,
        MatchSide teamSide
) {
}
