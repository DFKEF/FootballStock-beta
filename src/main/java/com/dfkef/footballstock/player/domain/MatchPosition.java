package com.dfkef.footballstock.player.domain;

/**
 * 그 경기 라인업 기준 포지션 (D33) — 클린시트 적격성은 {@code DEFENDER}만.
 * <p>
 * {@code Player.position}(표시용 메타데이터)과 다르다. 포지션을 바꿔 뛴 선수도
 * 그 경기에 실제로 선 자리로 판정하기 위해 경기별로 따로 기록한다.
 */
public enum MatchPosition {
    GOALKEEPER,
    DEFENDER,
    MIDFIELDER,
    FORWARD
}
