package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.feed.provider.ManualPlayerDataProvider;
import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.player.provider.dto.ListingData.PlayerListingInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamInfo;
import com.dfkef.footballstock.player.provider.dto.ListingData.TeamSeasonFixture;
import com.dfkef.footballstock.player.provider.dto.SeasonCompetitionStats;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 개발자 모드 수동 상장 — 요청 JSON과 경기 CSV로 받은 과거 데이터를 provider에 넣고 일반 상장 흐름을 그대로 실행한다.
 * <p>
 * <b>호출하는 곳</b> — {@code AdminPlayerController}({@code POST /api/admin/players/list-player/manual}).
 * 외부 API가 막혀 있거나 테스트 선수를 만들 때, 계산·저장·발행·봇 생성 규칙을 따로 두지 않고 {@code ListingService}를 재사용한다.
 */
@Service
@RequiredArgsConstructor
public class ManualListingService {

    private final ListingService listingService;

    /**
     * 수동 입력 한 건을 요청 전용 Provider로 만들고 기존 상장 흐름을 실행한다.
     * <p>
     * <b>흐름</b> — 요청의 목록들을 조회용 Map(시즌별 통계, 팀·시즌별 경기, 팀, 시즌별 달력)으로 바꾸고
     * → {@code ManualPlayerDataProvider.setData}로 넣은 뒤 → 그 provider를 두 provider 자리에 넘겨 {@code ListingService.listPlayer}를 호출한다.
     *
     * @param request 선수 기본 정보와 상장 계산에 필요한 과거 데이터
     * @param teamSeasonFixturesCsv 팀·시즌별 경기 목록 CSV
     * @return 생성된 선수 ID, 미분류 대회 경고와 원본 통계의 검토·처리 결과
     */
    @Transactional
    public AdminPlayerResponse.ListingResult listPlayer(ManualListingRequest request, MultipartFile teamSeasonFixturesCsv) {
        ListingRequest listingRequest = request.listingRequest();
        long externalPlayerId = listingRequest.externalPlayerId();

        // 선수·시즌으로 조회할 수 있도록 시즌 통계를 Map으로 정리한다.
        Map<Integer, List<SeasonCompetitionStats>> seasonStatsBySeason =
                request.seasonStats().stream()
                        .collect(Collectors.toUnmodifiableMap(
                                ManualListingRequest.SeasonStatsInput::seasonYear,
                                input -> List.copyOf(input.stats())
                        ));

        // 업로드한 경기 CSV를 팀·시즌 조회용 Map으로 정리한다.
        Map<Long, Map<Integer, List<TeamSeasonFixture>>> fixturesByTeamAndSeason =
                readTeamSeasonFixtures(teamSeasonFixturesCsv);

        // 기존 Provider 메서드가 사용하는 나머지 조회 Map을 준비한다.
        PlayerListingInfo playerInfo = new PlayerListingInfo(
                externalPlayerId,
                listingRequest.name(),
                listingRequest.photoUrl(),
                listingRequest.team(),
                listingRequest.position(),
                null,
                null);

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

        // 요청 전용 Provider에 담아 다른 상장 요청이 준비한 입력을 덮어쓰지 않는다.
        ManualPlayerDataProvider manualProvider = new ManualPlayerDataProvider();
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

    /*
        PRIVATE
     */

    /** 업로드한 경기 CSV를 임시 파일로 읽고 성공·실패와 관계없이 지운다. */
    private Map<Long, Map<Integer, List<TeamSeasonFixture>>> readTeamSeasonFixtures(
            MultipartFile teamSeasonFixturesCsv
    ) {
        if (teamSeasonFixturesCsv == null || teamSeasonFixturesCsv.isEmpty()) {
            throw new IllegalArgumentException("teamSeasonFixturesCsv must not be empty.");
        }

        Path csvPath = null;
        try {
            csvPath = Files.createTempFile("footballstock-team-season-fixtures-", ".csv");
            teamSeasonFixturesCsv.transferTo(csvPath);

            List<TeamSeasonFixtureCsvRow> rows = CsvTable.read(csvPath).parallelStream()
                    .map(row -> new TeamSeasonFixtureCsvRow(
                            row.positiveLong("teamId"),
                            row.positiveInt("seasonYear"),
                            new TeamSeasonFixture(
                                    row.positiveLong("externalFixtureId"),
                                    localDate(row, "kickoffDate"),
                                    row.positiveLong("leagueId"),
                                    row.required("statusShort"))))
                    .toList();
            if (rows.isEmpty()) {
                throw new IllegalStateException("Team season fixtures CSV contains no fixtures.");
            }

            return rows.stream()
                    .collect(Collectors.groupingBy(
                            TeamSeasonFixtureCsvRow::teamId,
                            Collectors.groupingBy(
                                    TeamSeasonFixtureCsvRow::seasonYear,
                                    Collectors.mapping(
                                            TeamSeasonFixtureCsvRow::fixture,
                                            Collectors.toUnmodifiableList()))));
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read uploaded team season fixtures CSV.", exception);
        } finally {
            if (csvPath != null) {
                try {
                    Files.deleteIfExists(csvPath);
                } catch (IOException ignored) {
                    // 임시 파일 삭제 실패는 상장 결과를 바꾸지 않는다.
                }
            }
        }
    }

    /** CSV 날짜를 API-Football 경기 날짜와 같은 ISO 형식으로 읽는다. */
    private LocalDate localDate(CsvTable.Row row, String name) {
        try {
            return LocalDate.parse(row.required(name));
        } catch (DateTimeParseException exception) {
            throw row.error("invalid date: " + name);
        }
    }

    /** CSV 한 행을 팀·시즌 묶음과 경기 값으로 함께 보관한다. */
    private record TeamSeasonFixtureCsvRow(
            long teamId,
            int seasonYear,
            TeamSeasonFixture fixture
    ) {
    }
}
