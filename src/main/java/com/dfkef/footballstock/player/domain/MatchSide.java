package com.dfkef.footballstock.player.domain;

/**
 * 그 경기에서 선수가 뛴 쪽 (D36).
 * <p>
 * {@code Fixture}에 홈·원정 난이도 가중치 {@code w}가 따로 스냅샷되므로,
 * 배당 계산이 둘 중 어느 쪽을 쓸지 고르려면 이 값이 있어야 한다.
 * <p>
 * <b>쓰는 곳</b> — 명단({@code FixtureListedPlayer.teamSide})에서 정해져 스탯 행({@link PlayerMatchStat#getTeamSide()})으로 옮겨지고,
 * {@code DividendService.settle}이 이 값으로 경기의 홈·원정 w 중 하나를 고른다.
 */
public enum MatchSide {

    HOME,
    AWAY
}
