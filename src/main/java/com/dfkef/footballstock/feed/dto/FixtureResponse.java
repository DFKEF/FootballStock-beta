package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.player.domain.MatchSide;
import java.time.Instant;

/** 공개 경기 조회 응답을 묶는다. 개인별 지급 대상과 보유량은 포함하지 않는다. */
public final class FixtureResponse {

    private FixtureResponse() {
    }

    /**
     * 경기 명단 선수의 저장된 가계산 또는 확정 배당 결과.
     * 만드는 곳: {@code DividendService.getFixtureDividends}.
     * 쓰는 곳: {@code GET /api/fixtures/{fixtureId}/dividend}.
     *
     * @param playerId 내부 선수 ID
     * @param playerName 선수 이름
     * @param teamSide 경기에서 뛴 홈·원정
     * @param minutes 출전 시간(분). 미수집이면 null
     * @param goals 골 수. 미수집이면 null
     * @param assists 도움 수. 미수집이면 null
     * @param ratingMilli 경기 평점 ×1,000. 미수집이면 null
     * @param redCards 퇴장 수. 미수집이면 null
     * @param statScoreMilli 저장된 배당 스탯 점수 ×1,000. 배당 결과 행이 없으면 null
     * @param dividendUnit 주당 배당 단위(unit)
     * @param difficultyWeightMilli 동결된 난이도 가중치 ×1,000. 미확정이면 null
     * @param perShareAmountUnit 저장된 주당 배당(unit). 배당 결과 행이 없으면 null
     * @param fixtureStatus 경기·정산 상태. 기존 생성자에서는 null
     * @param settledAt 배당 정산 완료 시각(UTC). 미정산이면 null
     */
    public record DividendPlayer(
            long playerId,
            String playerName,
            MatchSide teamSide,
            Integer minutes,
            Integer goals,
            Integer assists,
            Integer ratingMilli,
            Integer redCards,
            Long statScoreMilli,
            long dividendUnit,
            Long difficultyWeightMilli,
            Long perShareAmountUnit,
            FixtureStatus fixtureStatus,
            Instant settledAt
    ) {
        /** 기존 생성자 인자 형태를 유지하고 상태·정산 시각은 null로 둔다. */
        public DividendPlayer(
                long playerId, String playerName, MatchSide teamSide,
                Integer minutes, Integer goals, Integer assists, Integer ratingMilli, Integer redCards,
                Long statScoreMilli, long dividendUnit, Long difficultyWeightMilli, Long perShareAmountUnit
        ) {
            this(playerId, playerName, teamSide, minutes, goals, assists, ratingMilli, redCards,
                    statScoreMilli, dividendUnit, difficultyWeightMilli, perShareAmountUnit, null, null);
        }
    }
}
