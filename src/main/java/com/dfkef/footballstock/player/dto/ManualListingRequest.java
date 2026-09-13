package com.dfkef.footballstock.player.dto;

import com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.ListingData.TransferRecord;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;

/**
 * 개발자 모드에서 외부 API 없이 선수를 상장할 때 받는 전체 입력이다.
 *
 * <p>목록 형태의 요청은 {@code ManualListingService}가 조회용 Map으로 바꾸고,
 * {@code ManualPlayerDataProvider}가 기존 Provider 계약에 맞춰 필요한 값을 반환한다.</p>
 *
 * @param listingRequest 선수 표시 정보와 몸값
 * @param seasonStats 시즌별 대회 통계
 * @param teams 통계에 등장하는 팀 정보
 * @param transfers 선수 이적 기록. 이적이 없으면 빈 목록
 * @param teamSeasonFixtures 팀·시즌별 전체 경기 목록
 * @param seasonCalendars 시즌별 대회 기간
 */
public record ManualListingRequest(
        @NotNull @Valid ListingRequest listingRequest,
        @NotEmpty List<@Valid SeasonStatsInput> seasonStats,
        @NotEmpty List<@NotNull TeamInfo> teams,
        @NotNull List<@NotNull TransferRecord> transfers,
        @NotEmpty List<@Valid TeamSeasonFixturesInput> teamSeasonFixtures,
        @NotEmpty List<@Valid SeasonCalendarInput> seasonCalendars
) {

    /**
     * 한 시즌의 대회별 선수 통계를 묶는다.
     *
     * @param seasonYear 시즌 시작 연도
     * @param stats 팀·대회별 통계
     */
    public record SeasonStatsInput(
            @Positive int seasonYear,
            @NotEmpty List<@NotNull SeasonCompetitionStats> stats
    ) {
    }

    /**
     * 한 팀이 한 시즌에 치른 경기를 묶는다.
     *
     * @param teamId 팀 번호
     * @param seasonYear 시즌 시작 연도
     * @param fixtures 해당 팀의 시즌 경기 목록
     */
    public record TeamSeasonFixturesInput(
            @Positive long teamId,
            @Positive int seasonYear,
            @NotEmpty List<@NotNull TeamSeasonFixture> fixtures
    ) {
    }

    /**
     * 한 시즌에서 상장 계산에 사용하는 대회 기간을 묶는다.
     *
     * @param seasonYear 시즌 시작 연도
     * @param competitions 대회별 시작일과 종료일
     */
    public record SeasonCalendarInput(
            @Positive int seasonYear,
            @NotEmpty List<@NotNull CompetitionCalendar> competitions
    ) {
    }
}
