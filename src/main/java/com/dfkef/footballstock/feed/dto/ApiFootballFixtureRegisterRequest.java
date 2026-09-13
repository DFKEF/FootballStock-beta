package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.player.domain.MatchSide;
import java.util.List;

/**
 * 관리자가 자동 수집에서 빠진 API-Football 경기와 초기 배당 대상 명단을 등록하는 요청.
 *
 * @param externalFixtureId API-Football 경기 번호
 * @param playerList 경기 명단에 넣을 상장 선수 외부 번호와 홈·원정 선택
 */
public record ApiFootballFixtureRegisterRequest(
        String externalFixtureId,
        List<PlayerSelection> playerList
) {

    /**
     * 초기 명단에 넣을 선수 한 명의 선택 정보.
     *
     * @param externalPlayerId API-Football 선수 번호
     * @param teamSide 해당 경기에서 선수의 홈·원정 구분
     */
    public record PlayerSelection(
            long externalPlayerId,
            MatchSide teamSide
    ) {
    }
}
