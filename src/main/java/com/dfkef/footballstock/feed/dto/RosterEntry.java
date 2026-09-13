package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.player.domain.MatchSide;

/**
 * 소스가 무엇이든 명단은 이 모양으로 정규화된다.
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
