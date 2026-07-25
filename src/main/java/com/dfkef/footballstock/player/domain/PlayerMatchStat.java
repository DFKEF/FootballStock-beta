package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 경기별 선수 스탯 라인 — 배당 계산 S의 입력 (테이블 {@code player_match_stat}).
 * <p>
 * {@code StatScoreCalculator.Stat} 레코드와 <b>1:1</b>이다. 그래서
 * {@code DividendService.settle}은 이 행 하나를 읽어 {@code calculateMilli}에
 * 그대로 넘긴다 — 조립 로직이 없다. 시즌 집계 경로에 {@code SeasonStat}이 있듯,
 * 경기 집계 경로의 대응 모델이다.
 * <p>
 * <b>{@code PlayerMatchEvent}와 역할이 갈린다:</b>
 * <ul>
 *   <li>이벤트 = 타임라인. 봇이 골에 반응하고(D31), VAR은 supersede 사슬로 정정한다
 *   <li>스탯 라인 = FT 요약. 배당 계산의 입력이다
 * </ul>
 * 90분 풀타임 선발은 교체 이벤트가 0건이라 이벤트만으로는 출전 시간을 알 수 없고,
 * 라인업 포지션·팀 실점은 애초에 선수 이벤트가 아니다 — 그래서 둘 다 필요하다.
 * <p>
 * <b>쓰는 쪽:</b> provider가 FT 시점에 기록한다 — 리플레이는 픽스처 JSON,
 * 수기는 관리자 입력, API-Football은 {@code /fixtures/players} 응답. 세 소스 모두
 * 원래 이 모양으로 데이터를 준다. 구체 경로는 5단계에서 붙인다.
 * <p>
 * <b>결장자도 전부 0인 행을 만든다</b> — 결장은 0점으로 포함하며(D26), 행이 항상
 * 있으면 {@code settle}에서 "스탯 라인 없음" 분기가 사라진다.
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

    /** <b>그 경기의 실제 라인업 포지션</b> (D33) — {@code Player.position}(표시용)과 다르다. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatchPosition position;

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

    /** 그 경기 소속팀 실점. 클린시트 판정(DF + 60분+ + 팀 무실점, D27)의 유일한 입력. */
    @Column(nullable = false)
    private int teamGoalsConceded;
}
