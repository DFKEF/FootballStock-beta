package com.dfkef.footballstock.player.dto;

import java.time.Instant;

/**
 * 선수의 한 경기 확정 배당 응답.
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
 * @param perShareAmountUnit 주당 확정 배당(unit) = S × w × D
 * @param settledAt 배당 확정 시각
 * @param minutes 출전 시간(분). 경기 스탯이 없으면 null
 * @param goals 득점 수. 경기 스탯이 없으면 null
 * @param assists 도움 수. 경기 스탯이 없으면 null
 * @param redCards 퇴장 수. 경기 스탯이 없으면 null
 * @param ratingMilli 경기 평점 × 1,000. 경기 스탯이 없으면 null, 실제 0점은 0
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
        Integer ratingMilli
) {
}
