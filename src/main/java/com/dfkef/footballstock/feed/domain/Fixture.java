package com.dfkef.footballstock.feed.domain;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import jakarta.persistence.*;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 공식 클럽 경기 (D36 — EPL·FA컵·EFL컵·유럽대항전 포함, 친선전·국가대표 제외).
 * <p>
 * 킥오프 전에 1X2 odds 원본과 홈·원정 팀별 난이도 가중치 {@code w}를 스냅샷한다 (D36).
 * 결과를 본 뒤 소급 변경하지 않는다.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Fixture {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String provider;

    @Column(nullable = false, unique = true)
    private String externalFixtureId;

    @Column(nullable = false)
    private String competition;

    @Column(nullable = false)
    private String homeTeam;

    @Column(nullable = false)
    private String awayTeam;

    @Column(nullable = false)
    private Instant kickoffAt;

    /** 킥오프 전 1X2 decimal odds — 홈 승. {@code × 1,000} 고정 스케일 (부동소수점 금지, D22). 스냅샷 전엔 null. */
    @Column
    private Long homeWinOddsMilli;

    /** 킥오프 전 1X2 decimal odds — 무승부. {@code × 1,000} 고정 스케일. */
    @Column
    private Long drawOddsMilli;

    /** 킥오프 전 1X2 decimal odds — 원정 승. {@code × 1,000} 고정 스케일. */
    @Column
    private Long awayWinOddsMilli;

    /** 홈팀 난이도 가중치 {@code w × 1,000} (D36 — 범위 [500, 2000]). 스냅샷 전엔 null. */
    @Column
    private Long homeDifficultyWeightMilli;

    /** 원정팀 난이도 가중치 {@code w × 1,000} (D36). 같은 odds를 원정 관점(승↔패)으로 읽어 계산. */
    @Column
    private Long awayDifficultyWeightMilli;

    /** odds 출처 — 라이브(API-Football)·리플레이 JSON·관리자 수기·Elo 폴백 (D36). */
    @Column
    private String oddsSource;

    /** odds·w 스냅샷 시각 — 킥오프 전이어야 한다 (D36 소급 조작 차단). */
    @Column
    private Instant oddsSnapshottedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FixtureStatus status;

    /** FT를 수신해 종료 처리한 시각 — 정정 유예의 기산점이다. 종료 전엔 null. */
    @Column
    private Instant finishedAt;

    @Builder
    private Fixture(String provider, String externalFixtureId, String competition,
                    String homeTeam, String awayTeam, Instant kickoffAt, FixtureStatus status) {
        this.provider = provider;
        this.externalFixtureId = externalFixtureId;
        this.competition = competition;
        this.homeTeam = homeTeam;
        this.awayTeam = awayTeam;
        this.kickoffAt = kickoffAt;
        this.status = status;
    }

    /**
     * FT 신호를 받아 경기를 종료 상태로 바꾼다.
     * <p>
     * 정상 종료가 아니라 끝난 경기({@code VOID}), 정산 보류 경기({@code SETTLEMENT_HELD}),
     * 이미 정산된 경기({@code SETTLED})는 되돌리지 않는다.
     *
     * @param finishedAt 종료 처리 시각 — 정정 유예의 기산점으로 보관한다
     */
    public void finish(Instant finishedAt) {
        if (status == FixtureStatus.VOID
                || status == FixtureStatus.SETTLEMENT_HELD
                || status == FixtureStatus.SETTLED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.FINISHED;
        this.finishedAt = finishedAt;
    }

    /** 종료된 경기의 배당 정산을 관리자 검토가 끝날 때까지 보류한다. */
    public void holdSettlement() {
        if (status != FixtureStatus.FINISHED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.SETTLEMENT_HELD;
    }

    /** 정산 보류를 해제해 다시 자동 정산 대상인 종료 상태로 돌린다. */
    public void releaseSettlementHold() {
        if (status != FixtureStatus.SETTLEMENT_HELD) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.FINISHED;
    }

    /**
     * 정정 유예가 끝나고 그 경기 배당이 전부 확정되면 정산 완료로 바꾼다.
     * <p>
     * {@code FINISHED}에서만 넘어간다 — 아직 종료 처리되지 않은 경기나 이미 정산된
     * 경기를 다시 정산 완료로 표시하지 않는다.
     */
    public void markSettled() {
        if (status != FixtureStatus.FINISHED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.SETTLED;
    }

    /** 킥오프 신호를 받아 예정 경기를 라이브 상태로 바꾼다. */
    public void markLive() {
        if (status == FixtureStatus.LIVE) {
            return;
        }
        if (status != FixtureStatus.SCHEDULED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.LIVE;
    }

    /** 취소·연기·중단 신호를 받아 자동 배당하지 않는 종료 상태로 바꾼다. */
    public void markVoid() {
        if (status == FixtureStatus.VOID) {
            return;
        }
        if (status == FixtureStatus.FINISHED
                || status == FixtureStatus.SETTLEMENT_HELD
                || status == FixtureStatus.SETTLED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.VOID;
    }

    /** 킥오프 전에 확정한 odds와 계산된 홈·원정 난이도 가중치를 한 번만 저장한다. */
    public void snapshotOdds(long homeWinOddsMilli, long drawOddsMilli, long awayWinOddsMilli,
                             long homeDifficultyWeightMilli, long awayDifficultyWeightMilli,
                             String oddsSource, Instant snapshottedAt) {
        if (homeWinOddsMilli <= 1_000 || drawOddsMilli <= 1_000 || awayWinOddsMilli <= 1_000
                || oddsSource == null || oddsSource.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        if (oddsSnapshottedAt != null || !snapshottedAt.isBefore(kickoffAt)) {
            throw new BusinessException(ErrorCode.ODDS_SNAPSHOT_NOT_ALLOWED);
        }

        this.homeWinOddsMilli = homeWinOddsMilli;
        this.drawOddsMilli = drawOddsMilli;
        this.awayWinOddsMilli = awayWinOddsMilli;
        this.homeDifficultyWeightMilli = homeDifficultyWeightMilli;
        this.awayDifficultyWeightMilli = awayDifficultyWeightMilli;
        this.oddsSource = oddsSource;
        this.oddsSnapshottedAt = snapshottedAt;
    }
}
