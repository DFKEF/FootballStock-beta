package com.dfkef.footballstock.player.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 지원 대회에 부여한 내부 분류 한 행 — {@code league.id → CompetitionType}(테이블 {@code competition_classification}).
 * <p>
 * 카탈로그({@link Competition})와 분리해 저장하고 CSV의 분류가 바뀌면 함께 갱신한다.
 * 행이 없는 대회는 "아직 판단하지 않음"이고, 상장 계산에서 그런 대회를 만나면 조용히 버리지 않고 실패시킨다.
 * <p>
 * <b>읽는 곳</b> — {@code ListingService}(상장 때 대회별 {@code c} 선택·제외 판단),
 * {@code APIbasedSyncService}(이 표에 있는 대회의 경기만 자동 등록).
 */
@Entity
@Table(name = "competition_classification")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CompetitionClassification {

    @Id
    @Column(name = "api_football_league_id")
    private Long apiFootballLeagueId;

    @Enumerated(EnumType.STRING)
    @Column(name = "competition_type", nullable = false, length = 30)
    private CompetitionType competitionType;

    @Builder
    private CompetitionClassification(
            Long apiFootballLeagueId,
            CompetitionType competitionType
    ) {
        this.apiFootballLeagueId = apiFootballLeagueId;
        this.competitionType = competitionType;
    }

    /**
     * CSV의 분류가 바뀌었을 때 이 대회의 내부 분류를 바꾼다.
     * <p>
     * 분류가 바뀌면 상장 계산에서 이 대회에 적용하는 계수({@code HistoricalScoreNormalizer.coefficientFor})도 달라진다.
     * <b>호출하는 곳</b> — {@code CompetitionCatalogSync.sync}(저장된 분류와 CSV의 분류가 다를 때).
     *
     * @param competitionType CSV에서 읽은 새 분류
     */
    public void changeType(CompetitionType competitionType) {
        this.competitionType = competitionType;
    }
}
