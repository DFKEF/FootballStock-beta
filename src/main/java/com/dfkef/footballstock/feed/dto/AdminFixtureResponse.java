package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.player.domain.MatchSide;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import java.time.Instant;

/**
 * 관리자 경기·정산 화면의 조회 응답.
 * <p>
 * 응답 record만 묶어 두는 이름표 클래스라 인스턴스를 만들지 않는다.
 * <b>쓰는 곳</b> — {@code AdminFixtureController}({@code GET /api/admin/fixtures}, {@code GET /api/admin/fixtures/{fixtureId}/roster}).
 */
public final class AdminFixtureResponse {

    private AdminFixtureResponse() {
    }

    /**
     * 저장된 최신 스탯을 사용한 주당 배당 예상액. 미수집 스탯·계산 불가 금액은 null이다.
     * @param playerId 내부 선수 ID
     * @param playerName 선수 이름
     * @param teamSide 경기에서 뛴 홈·원정
     * @param minutes 출전 시간(분). 미수집이면 null
     * @param goals 골 수. 미수집이면 null
     * @param assists 도움 수. 미수집이면 null
     * @param ratingMilli 경기 평점 ×1,000. 미수집이면 null
     * @param redCards 퇴장 수. 미수집이면 null
     * @param statScoreMilli 현재 스탯 점수 ×1,000. 미수집이면 null
     * @param dividendUnit 주당 배당 단위(unit)
     * @param difficultyWeightMilli 동결된 난이도 가중치 ×1,000. 미확정이면 null
     * @param perShareAmountUnit 예상 주당 배당(unit). 자료가 부족하면 null
     */
    public record DividendPreviewPlayer(
            long playerId, String playerName, MatchSide teamSide,
            Integer minutes, Integer goals, Integer assists, Integer ratingMilli, Integer redCards,
            Long statScoreMilli, long dividendUnit, Long difficultyWeightMilli, Long perShareAmountUnit
    ) {
    }

    /**
     * 경기 목록의 한 행. {@code Fixture} 엔티티에서 화면에 필요한 값만 옮긴다.
     * <p>
     * <b>만드는 곳</b> — {@code AdminFixtureController.getFixtures}.
     *
     * @param id 내부 경기 ID
     * @param provider 경기를 등록한 공급자 키(API·수기·리플레이)
     * @param externalFixtureId 공급자 쪽 경기 번호
     * @param competition 대회 이름
     * @param homeTeam 홈팀 이름
     * @param awayTeam 원정팀 이름
     * @param kickoffAt 킥오프 시각
     * @param status 경기·정산 상태
     * @param homeWinOddsMilli 홈 승 배당률 × 1,000. 없으면 {@code null}
     * @param drawOddsMilli 무승부 배당률 × 1,000. 없으면 {@code null}
     * @param awayWinOddsMilli 원정 승 배당률 × 1,000. 없으면 {@code null}
     */
    public record FixtureRow(
            long id,
            String provider,
            String externalFixtureId,
            String competition,
            String homeTeam,
            String awayTeam,
            Instant kickoffAt,
            FixtureStatus status,
            Long homeWinOddsMilli,
            Long drawOddsMilli,
            Long awayWinOddsMilli
    ) {
    }

    /**
     * 경기 배당 대상 명단의 선수 한 명.
     * <p>
     * <b>만드는 곳</b> — {@code FixtureRosterService.findRosterDetails}(명단 행과 선수 표시 정보를 합친다).
     *
     * @param playerId 내부 선수 ID
     * @param externalPlayerId API-Football 선수 번호. 없으면 {@code null}
     * @param playerName 선수 이름
     * @param teamSide 명단을 확정할 때 정한 홈·원정
     * @param externalTeamId 명단을 확정할 때의 소속 팀 번호
     */
    public record RosterPlayer(
            long playerId,
            Long externalPlayerId,
            String playerName,
            MatchSide teamSide,
            long externalTeamId
    ) {
    }

}
