package com.dfkef.footballstock.player.dto;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import java.time.Instant;

/**
 * 선수의 한 경기 가계산 또는 확정 배당 응답. 경기 상태와 완료 시각으로 지급 여부를 구분한다.
 * <p>
 * <b>만드는 곳</b> — {@code PlayerService.toDividendResponse}({@code DividendPayoutRepository.PlayerDividendHistory}를 옮겨 담는다).
 * <b>쓰는 곳</b> — {@code GET /api/players/{id}/dividend}.
 *
 * @param fixtureId 경기 ID
 * @param competition 대회 이름
 * @param homeTeam 홈팀 이름
 * @param awayTeam 원정팀 이름
 * @param kickoffAt 경기 시작 시각
 * @param statScoreMilli 배당 계산에 사용한 경기 점수 S(×1,000). 난이도 w를 곱하기 전 값이다
 * @param perShareAmountUnit 저장된 가계산 또는 확정 주당 배당(unit) = S × w × D
 * @param settledAt 배당 정산 완료 시각(UTC). 미정산이면 null
 * @param minutes 출전 시간(분). 경기 스탯이 없으면 null
 * @param goals 득점 수. 경기 스탯이 없으면 null
 * @param assists 도움 수. 경기 스탯이 없으면 null
 * @param redCards 퇴장 수. 경기 스탯이 없으면 null
 * @param ratingMilli 경기 평점 × 1,000. 경기 스탯이 없으면 null, 실제 0점은 0
 * @param fixtureStatus 경기·정산 상태. 기존 생성자에서는 null
 */
public record PlayerDividendResponse(
        long fixtureId,
        String competition,
        String homeTeam,
        String awayTeam,
        Instant kickoffAt,
        long statScoreMilli,
        long perShareAmountUnit,
        Instant settledAt,
        Integer minutes,
        Integer goals,
        Integer assists,
        Integer redCards,
        Integer ratingMilli,
        FixtureStatus fixtureStatus
) {
    /** 기존 응답 생성 호출은 경기 상태를 지정하지 않고 유지한다. */
    public PlayerDividendResponse(
            long fixtureId, String competition, String homeTeam, String awayTeam,
            Instant kickoffAt, long statScoreMilli, long perShareAmountUnit, Instant settledAt,
            Integer minutes, Integer goals, Integer assists, Integer redCards, Integer ratingMilli
    ) {
        this(fixtureId, competition, homeTeam, awayTeam, kickoffAt, statScoreMilli,
                perShareAmountUnit, settledAt, minutes, goals, assists, redCards, ratingMilli, null);
    }
}
