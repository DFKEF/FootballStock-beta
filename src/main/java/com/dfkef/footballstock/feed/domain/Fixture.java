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

    /** API-Football {@code league.id}. 수기·리플레이 경기에는 없을 수 있다. */
    @Column
    private Long externalCompetitionId;

    @Column(nullable = false)
    private String competition;

    /** API-Football 홈팀 {@code team.id}. */
    @Column
    private Long homeExternalTeamId;

    @Column(nullable = false)
    private String homeTeam;

    /** API-Football 원정팀 {@code team.id}. */
    @Column
    private Long awayExternalTeamId;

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

    /**
     * odds·w 스냅샷 시각.
     *
     * <p>수기·리플레이 odds는 소급 조작을 막기 위해 킥오프 전에만 저장한다.
     * API-Football은 킥오프 뒤에도 프리매치 odds를 돌려주므로 D36 예외로 저장할 수 있다.</p>
     */
    @Column
    private Instant oddsSnapshottedAt;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private FixtureStatus status;

    /** FT를 수신해 종료 처리한 시각 — 정정 유예의 기산점이다. 종료 전엔 null. */
    @Column
    private Instant finishedAt;

    /** 관리자가 누락된 경기 명단을 직접 확인했는지 나타낸다. */
    @Column(nullable = false)
    private boolean manualRosterConfirmed;

    @Builder
    private Fixture(String provider, String externalFixtureId, Long externalCompetitionId,
                    String competition, Long homeExternalTeamId, String homeTeam,
                    Long awayExternalTeamId, String awayTeam, Instant kickoffAt,
                    FixtureStatus status) {
        this.provider = provider;
        this.externalFixtureId = externalFixtureId;
        this.externalCompetitionId = externalCompetitionId;
        this.competition = competition;
        this.homeExternalTeamId = homeExternalTeamId;
        this.homeTeam = homeTeam;
        this.awayExternalTeamId = awayExternalTeamId;
        this.awayTeam = awayTeam;
        this.kickoffAt = kickoffAt;
        this.status = status;
    }

    /** 관리자가 선택한 홈·원정 명단이 저장됐음을 확정한다. */
    public void confirmManualRoster() {
        this.manualRosterConfirmed = true;
    }

    /**
     * API 재조회 결과로 경기 표시 정보와 킥오프를 갱신한다.
     *
     * @param externalCompetitionId API-Football 대회 번호
     * @param competition 화면에 표시할 대회 이름
     * @param homeExternalTeamId API-Football 홈팀 번호
     * @param homeTeam 화면에 표시할 홈팀 이름
     * @param awayExternalTeamId API-Football 원정팀 번호
     * @param awayTeam 화면에 표시할 원정팀 이름
     * @param kickoffAt API가 현재 알려 준 킥오프 시각
     * @return 기존 킥오프와 달라져 30분 전 작업을 다시 예약해야 하면 {@code true}
     */
    public boolean updateFromApi(long externalCompetitionId, String competition,
                                 long homeExternalTeamId, String homeTeam,
                                 long awayExternalTeamId, String awayTeam,
                                 Instant kickoffAt) {
        boolean kickoffChanged = !this.kickoffAt.equals(kickoffAt);
        this.externalCompetitionId = externalCompetitionId;
        this.competition = competition;
        this.homeExternalTeamId = homeExternalTeamId;
        this.homeTeam = homeTeam;
        this.awayExternalTeamId = awayExternalTeamId;
        this.awayTeam = awayTeam;
        this.kickoffAt = kickoffAt;
        return kickoffChanged;
    }

    /**
     * 새 일정이나 관리자 odds가 확인된 {@code VOID} 경기를 {@code SCHEDULED}로 복구한다.
     * 이미 예정 상태면 그대로 둔다.
     * {@code FINISHED}, {@code SETTLEMENT_HELD}, {@code SETTLED}를 포함한 다른 상태는
     * 이전 단계로 되돌리지 않고 요청을 거절한다.
     */
    public void restoreScheduled() {
        if (status == FixtureStatus.SCHEDULED) {
            return;
        }
        if (status != FixtureStatus.VOID) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        this.status = FixtureStatus.SCHEDULED;
    }

    /**
     * FT 신호를 받아 경기를 종료 상태로 바꾼다.
     * <p>
     * 정상 종료가 아니라 끝난 경기({@code VOID}), 정산 보류 경기({@code SETTLEMENT_HELD}),
     * 이미 정산된 경기({@code SETTLED}), 배당을 취소한 경기({@code SETTLEMENT_CANCELED})는 되돌리지 않는다.
     *
     * @param finishedAt 종료 처리 시각 — 정정 유예의 기산점으로 보관한다
     */
    public void finish(Instant finishedAt) {
        if (status == FixtureStatus.VOID
                || status == FixtureStatus.SETTLEMENT_HELD
                || status == FixtureStatus.SETTLED
                || status == FixtureStatus.SETTLEMENT_CANCELED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.FINISHED;
        this.finishedAt = finishedAt;
    }

    /**
     * {@code FINISHED} 경기의 배당 정산만 관리자 검토가 끝날 때까지 보류한다.
     * 선수의 거래 가능 상태는 변경하지 않는다.
     */
    public void holdSettlement() {
        if (status != FixtureStatus.FINISHED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.SETTLEMENT_HELD;
    }

    /**
     * 정산 보류를 해제해 다시 자동 정산 대상인 {@code FINISHED}로 돌린다.
     * {@code finishedAt}은 유지되므로 유예가 이미 끝났다면 다음 정산 회차에 처리될 수 있다.
     */
    public void releaseSettlementHold() {
        if (status != FixtureStatus.SETTLEMENT_HELD) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.FINISHED;
    }

    /**
     * 보류 중인 경기의 배당을 영구히 취소한다.
     * {@code SETTLEMENT_HELD}에서만 넘어가며, 취소한 경기는 다시 정산 대상으로 돌아가지 않는다.
     */
    public void cancelSettlement() {
        if (status != FixtureStatus.SETTLEMENT_HELD) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.SETTLEMENT_CANCELED;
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

    /**
     * 외부 API의 진행 상태를 확인한 {@code SCHEDULED} 경기를 {@code LIVE}로 바꾼다.
     * 예정 시각만 지났다는 이유로 호출하는 메서드는 아니다.
     */
    public void markLive() {
        if (status == FixtureStatus.LIVE) {
            return;
        }
        if (status != FixtureStatus.SCHEDULED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.LIVE;
    }

    /**
     * 취소·시각 미정·중단처럼 자동 배당할 수 없는 경기를 {@code VOID}로 바꾼다.
     * API가 새 킥오프를 제공하면 {@link #restoreScheduled()}로 복구할 수 있다.
     */
    public void markVoid() {
        if (status == FixtureStatus.VOID) {
            return;
        }
        if (status == FixtureStatus.FINISHED
                || status == FixtureStatus.SETTLEMENT_HELD
                || status == FixtureStatus.SETTLED
                || status == FixtureStatus.SETTLEMENT_CANCELED) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }

        this.status = FixtureStatus.VOID;
    }

    /**
     * 1X2 배당률과 홈·원정 난이도 가중치를 한 번만 저장한다.
     *
     * <p>일반 공급자는 킥오프 전에만 저장할 수 있다. API-Football의 프리매치 odds와
     * 관리자가 확인해 입력한 수기 odds는 킥오프 이후에도 저장할 수 있다.
     * 소스와 관계없이 이미 저장된 odds는 다시 저장할 수 없다.</p>
     *
     * @param homeWinOddsMilli 홈 승 배당률 × 1,000
     * @param drawOddsMilli 무승부 배당률 × 1,000
     * @param awayWinOddsMilli 원정 승 배당률 × 1,000
     * @param homeDifficultyWeightMilli 홈팀 관점 난이도 가중치 × 1,000
     * @param awayDifficultyWeightMilli 원정팀 관점 난이도 가중치 × 1,000
     * @param oddsSource 배당률 공급자 키
     * @param snapshottedAt 배당률과 가중치를 확정한 시각
     */
    public void snapshotOdds(long homeWinOddsMilli, long drawOddsMilli, long awayWinOddsMilli,
                             long homeDifficultyWeightMilli, long awayDifficultyWeightMilli,
                             String oddsSource, Instant snapshottedAt) {
        if (homeWinOddsMilli <= 1_000 || drawOddsMilli <= 1_000 || awayWinOddsMilli <= 1_000
                || oddsSource == null || oddsSource.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        boolean isLateOddsSource = "API_FOOTBALL".equals(oddsSource)
                || "MANUAL".equals(oddsSource);
        if (oddsSnapshottedAt != null) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
        }
        if (!isLateOddsSource && !snapshottedAt.isBefore(kickoffAt)) {
            throw new BusinessException(ErrorCode.INVALID_FIXTURE);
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
