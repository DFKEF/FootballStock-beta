package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.feed.provider.ManualPlayerDataProvider;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 개발자 모드의 수동 입력을 기존 상장 Provider가 조회할 Map으로 준비한다. */
@Service
@RequiredArgsConstructor
public class ManualListingService {

    private final ListingService listingService;
    private final ManualPlayerDataProvider manualProvider;

    /**
     * 수동 입력 한 건을 요청 전용 Provider로 만들고 기존 상장 흐름을 실행한다.
     *
     * @param request 선수 기본 정보와 상장 계산에 필요한 과거 데이터
     * @return 생성된 선수 ID
     */
    @Transactional
    public long listPlayer(ManualListingRequest request) {
        ListingRequest listingRequest = request.listingRequest();
        long externalPlayerId = listingRequest.externalPlayerId();

        // 선수·시즌으로 조회할 수 있도록 시즌 통계를 Map으로 정리한다.
        Map<Integer, List<SeasonCompetitionStats>> seasonStatsBySeason =
                request.seasonStats().stream()
                        .collect(Collectors.toUnmodifiableMap(
                                ManualListingRequest.SeasonStatsInput::seasonYear,
                                input -> List.copyOf(input.stats())
                        ));

        // 팀·시즌으로 조회할 수 있도록 팀 경기 목록을 Map으로 정리한다.
        Map<Long, Map<Integer, List<TeamSeasonFixture>>> fixturesByTeamAndSeason =
                request.teamSeasonFixtures().stream()
                        .collect(Collectors.groupingBy(
                                ManualListingRequest.TeamSeasonFixturesInput::teamId,
                                Collectors.toUnmodifiableMap(
                                        ManualListingRequest.TeamSeasonFixturesInput::seasonYear,
                                        input -> List.copyOf(input.fixtures())
                                )
                        ));

        // 기존 Provider 메서드가 사용하는 나머지 조회 Map을 준비한다.
        PlayerListingInfo playerInfo = new PlayerListingInfo(
                externalPlayerId,
                listingRequest.name(),
                listingRequest.photoUrl(),
                listingRequest.team(),
                listingRequest.position());

        Map<Long, TeamInfo> teamMap = request.teams().stream()
                .collect(Collectors.toUnmodifiableMap(
                        TeamInfo::apiFootballTeamId,
                        team -> team
                ));

        Map<Integer, List<com.dfkef.footballstock.player.provider.dto.ListingData.CompetitionCalendar>>
                calendarBySeason = request.seasonCalendars().stream()
                .collect(Collectors.toUnmodifiableMap(
                        ManualListingRequest.SeasonCalendarInput::seasonYear,
                        input -> List.copyOf(input.competitions())
                ));

        manualProvider.setData(
                Map.of(externalPlayerId, playerInfo),
                Map.of(externalPlayerId, seasonStatsBySeason),
                teamMap,
                Map.of(externalPlayerId, List.copyOf(request.transfers())),
                fixturesByTeamAndSeason,
                calendarBySeason
        );

        // 계산·저장·주식 발행·봇 생성은 일반 상장과 같은 흐름을 사용한다.
        return listingService.listPlayer(listingRequest, manualProvider, manualProvider);
    }
}
