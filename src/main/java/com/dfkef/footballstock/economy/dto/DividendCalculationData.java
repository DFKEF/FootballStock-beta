package com.dfkef.footballstock.economy.dto;

import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.player.dto.StatScoreData.Stat;

/** 배당 계산에서 ORM 조회가 끝난 후 사용하는 불변 입력. */
public final class DividendCalculationData {
    private DividendCalculationData() {
    }

    /**
     * 선수 한 명의 배당 계산 입력. 만드는 곳·쓰는 곳: {@code DividendService.getFixtureDividendPreview}.
     *
     * @param playerId 내부 선수 ID
     * @param playerName 선수 표시 이름
     * @param teamSide 경기에서 뛴 홈·원정
     * @param stat 현재 저장 스탯. 미수집이면 null
     * @param dividendUnit 선수 주당 배당 단위(unit)
     * @param weight 동결된 난이도 가중치 ×1,000. 미확정이면 null
     */
    public record Input(long playerId, String playerName, MatchSide teamSide,
                        Stat stat, long dividendUnit, Long weight) {
    }
}
