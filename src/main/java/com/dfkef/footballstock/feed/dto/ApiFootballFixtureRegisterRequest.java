package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.player.domain.MatchSide;
import java.util.List;

/**
 * 관리자가 자동 수집에서 빠진 API-Football 경기와 초기 배당 대상 명단을 등록하는 요청.
 * <p>
 * <b>쓰는 곳</b> — {@code AdminFixtureController.registerApiFootballFixture}({@code POST /api/admin/fixtures/register/api}) 요청 본문.
 * {@code APIbasedSyncService.registerFixture(ApiFootballFixtureRegisterRequest)}가 경기 조회와 초기 명단 저장에 쓴다.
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
     * <p>
     * {@code APIbasedSyncService.createInitialRoster}가 경기의 홈·원정 팀 번호를 붙여 {@code RosterEntry}로 바꾼다.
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
