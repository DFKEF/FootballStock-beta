package com.dfkef.footballstock.economy.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 경기·선수 한 쌍의 배당 정산 확정 기록(테이블 {@code dividend_payout}).
 * <p>
 * {@code UNIQUE(fixture_id, player_id)} 제약이 이중 정산을 DB에서 막는다(§5 멱등성) — 코드의 "이미 했나" 검사와 달리
 * 검사와 저장 사이에 다른 스레드가 끼어들 틈이 없다. 주당 배당이 0이어도 "정산 완료" 표시로 행을 남긴다.
 * <p>
 * <b>만드는 곳</b> — {@code DividendService.settle}. 이 행의 ID가 배당 거래 기록의 {@code refId}가 된다.
 * <br><b>읽는 곳</b> — 정산 여부 확인({@code DividendService.isPlayerSettled}), 선수 상세의 경기별 배당 이력({@code PlayerService}),
 * VALUE 봇 기대치 계산({@code BotContextFactory}).
 */
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"fixture_id", "player_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DividendPayout {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 정산한 경기 ID. {@code playerId}와 함께 UNIQUE. */
    @Column(name = "fixture_id", nullable = false)
    private Long fixtureId;

    @Column(name = "player_id", nullable = false)
    private Long playerId;

    /** 스탯 점수 S × 1,000. 경기 난이도 w를 곱하기 전 값이다. */
    @Column(nullable = false)
    private long statScoreMilli;

    /** 주당 배당(unit, 내림 — D22) = S × w × D. */
    @Column(nullable = false)
    private long perShareAmount;

    /** 정산 시각. VALUE 봇 기대치 계산은 {@code settledAt <= 틱 기준 시각}인 행만 포함한다. */
    @Column(nullable = false)
    private Instant settledAt;

    @Builder
    private DividendPayout(Long fixtureId, Long playerId, long statScoreMilli,
                           long perShareAmount, Instant settledAt) {
        this.fixtureId = fixtureId;
        this.playerId = playerId;
        this.statScoreMilli = statScoreMilli;
        this.perShareAmount = perShareAmount;
        this.settledAt = settledAt;
    }
}
