package com.dfkef.footballstock.economy.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.util.Objects;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 경기·선수 한 쌍의 가계산 또는 확정 배당 결과(테이블 {@code dividend_payout}).
 * <p>
 * {@code UNIQUE(fixture_id, player_id)}는 결과 행의 중복을 막는다.
 * 지급 중복은 경기 잠금 안에서 완료 여부를 다시 확인하고 지급·완료 표시를 같은 트랜잭션으로 처리해 막는다.
 * {@code settledAt}이 null이면 가계산이며, 실제 0원도 완료 시각이 있으면 정산 완료다.
 * <p>
 * <b>만드는 곳</b> — {@code DividendService.onFullTime}·가계산 갱신·{@code settle}.
 * 최종 지급은 같은 행의 ID를 배당 거래 기록의 {@code refId}로 사용한다.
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

    /** 정산 완료 시각(UTC). null은 미지급 가계산이며, 봇 이력은 완료된 행만 포함한다. */
    @Column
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

    /** 지급 전 가계산의 점수·주당 금액만 갱신한다. 완료된 결과는 유지한다. 호출: {@code DividendService.saveProvisionalDividend}. */
    public void updateProvisional(long scoreMilli, long perShareAmountUnit) {
        if (settledAt != null) {
            return;
        }
        this.statScoreMilli = scoreMilli;
        this.perShareAmount = perShareAmountUnit;
    }

    /**
     * 같은 결과 행을 최종 배당으로 확정한다. 완료된 결과는 다시 변경하지 않는다.
     * <p>호출: {@code DividendService.settle}(주당 0원, 받을 회원 없음, 지급 직후 세 곳).
     */
    public void completeSettlement(long scoreMilli, long perShareAmountUnit, Instant settledAt) {
        if (this.settledAt != null) {
            return;
        }
        this.statScoreMilli = scoreMilli;
        this.perShareAmount = perShareAmountUnit;
        this.settledAt = Objects.requireNonNull(settledAt);
    }
}
