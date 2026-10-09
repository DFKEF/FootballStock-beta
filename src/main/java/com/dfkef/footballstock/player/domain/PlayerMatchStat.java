package com.dfkef.footballstock.player.domain;

import com.dfkef.footballstock.player.dto.StatScoreData.Stat;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 경기별 선수 스탯 라인 — 배당 계산 S의 입력 (테이블 {@code player_match_stat}).
 * <p>
 * {@code Stat} 레코드와 계산 입력이 1:1이고,
 * 배당 가중치 선택용 {@code teamSide}를 추가로 가진다. 그래서
 * {@code DividendService.settle}은 이 행 하나를 읽어 {@code calculateMilli}에
 * 넘길 수 있다. 시즌 집계 경로의 {@code SeasonCompetitionStats}에 대응하는
 * 경기 집계 모델이다.
 * <p>
 * <b>{@code PlayerMatchEvent}와 역할이 갈린다:</b>
 * <ul>
 *   <li>이벤트 = 타임라인. 봇이 골에 반응하고(D31), VAR은 supersede 사슬로 정정한다
 *   <li>스탯 라인 = FT 요약. 배당 계산의 입력이다
 * </ul>
 * 90분 풀타임 선발은 교체 이벤트가 0건이라 이벤트만으로는 출전 시간을 알 수 없고,
 * 평점도 이벤트가 아니다 — 그래서 스탯 라인이 별도로 필요하다.
 * <p>
 * <b>만드는 곳</b> — {@code StatIngestService}. 세 소스(API-Football 통합 {@code /fixtures} 응답의 {@code players} 블록,
 * 리플레이 JSON, 관리자 입력)가 모두 이 서비스로 저장한다. 정산 직전 최종 확인에서 같은 키로 다시 저장하면 행이 덮어써진다.
 * <p>
 * <b>결장자도 전부 0인 행을 만든다</b> — 결장은 0점으로 포함하며(D26), 행이 항상
 * 있으면 {@code settle}에서 "스탯 라인 없음" 분기가 사라진다. 결장 행의 평점은 저장할 때 6500(기여 0)이다.
 * <p>
 * 연관관계 매핑 대신 스칼라 ID를 쓴다(§3.2 DDD 예외): economy의
 * {@code DividendService}가 이 행을 읽는데 연관관계를 걸면 패키지 의존이 늘고,
 * 이 행에서 {@code Fixture}·{@code Player} 객체로 타고 갈 일도 없다.
 */
@Entity
@Table(name = "player_match_stat")
@IdClass(PlayerMatchStatId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PlayerMatchStat {

    @Id
    @Column(name = "fixture_id")
    private Long fixtureId;

    @Id
    @Column(name = "player_id")
    private Long playerId;

    /** 출전 시간(분). 60분 경계로 출전 기본점이 갈린다 (60분+ 1.0 / 1~59분 0.5 / 0분 0). */
    @Column(nullable = false)
    private int minutes;

    @Column(nullable = false)
    private int goals;

    @Column(nullable = false)
    private int assists;

    /** 경기 평점 × 1,000 (8.5 → {@code 8500}). 부동소수점 금지 (D22). */
    @Column(nullable = false)
    private int ratingMilli;

    /** 레드카드 수 — 페널티 항(−4점). */
    @Column(nullable = false)
    private int redCards;

    /**
     * 그 경기에서 뛴 쪽. 배당의 {@code w}를 {@code Fixture}의 홈·원정 가중치 중
     * 어느 쪽으로 고를지 정하는 유일한 근거다 (D36).
     * <p>
     * {@code side}가 아니라 {@code teamSide}인 이유: 이 프로젝트에서 {@code side}는
     * 이미 주문 방향(BUY/SELL)을 뜻한다 ({@code Order.side}).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatchSide teamSide;

    @Builder
    private PlayerMatchStat(Long fixtureId, Long playerId,
                            int minutes, int goals, int assists,
                            int ratingMilli, int redCards, MatchSide teamSide) {
        this.fixtureId = fixtureId;
        this.playerId = playerId;
        this.minutes = minutes;
        this.goals = goals;
        this.assists = assists;
        this.ratingMilli = ratingMilli;
        this.redCards = redCards;
        this.teamSide = teamSide;
    }
}
