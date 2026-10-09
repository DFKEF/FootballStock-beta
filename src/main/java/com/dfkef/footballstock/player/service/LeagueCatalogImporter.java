package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogEntry;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogSyncResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 리그 CSV로 대회 카탈로그와 날짜별 강도 스냅샷을 저장한다.
 * <p>
 * 한 번의 업로드가 두 가지를 남긴다. 하나는 {@code DOMESTIC_LEAGUE} 카탈로그({@code CompetitionCatalogSync}),
 * 다른 하나는 업로드 날짜를 기준일로 하는 {@code league_strength_snapshot} 묶음이다.
 * 상장 계산은 그 묶음에서 리그 강도를 읽는다(D41).
 * <p>
 * <b>호출하는 곳</b> — {@code AdminPlayerController}({@code POST /api/admin/players/imports/leagues},
 * {@code GET /api/admin/players/imports/status}).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class LeagueCatalogImporter {

    private static final String SOURCE = "OPTA";

    private final CompetitionCatalogSync competitionCatalogSync;
    private final CompetitionRepository competitionRepository;
    private final LeagueStrengthCalculator leagueStrengthCalculator;
    private final LeagueStrengthSnapshotRepository snapshotRepository;
    private final Clock clock;

    /** 가장 최근 Opta 묶음의 기준일. 한 번도 올리지 않았으면 {@code null}. 호출: {@code AdminPlayerController.getImportStatus}. */
    public LocalDate latestSnapshotDate() {
        return snapshotRepository.findLatestSourceAsOfDate(SOURCE).orElse(null);
    }

    /** 그 기준일 묶음에 들어 있는 리그 수. 기준일이 {@code null}이면 0이다. 호출: {@code AdminPlayerController.getImportStatus}. */
    public long countSnapshots(LocalDate sourceAsOfDate) {
        return sourceAsOfDate == null ? 0L
                : snapshotRepository.countBySourceAndSourceAsOfDate(SOURCE, sourceAsOfDate);
    }

    /**
     * 업로드한 리그 CSV를 임시 파일로 내린 뒤 {@link #importCatalog(Path)}에 넘긴다.
     * <p>
     * 임시 파일은 성공·실패와 관계없이 지우고, 삭제가 실패하면 경고만 남긴다.
     * <b>호출하는 곳</b> — {@code AdminPlayerController.importLeagues}.
     *
     * @param leagueCsv 관리자가 올린 리그 목록 CSV
     * @return 카탈로그 동기화 결과와 이번에 저장한 강도 행 수
     */
    @Transactional
    public LeagueImportResult importCatalog(MultipartFile leagueCsv) {
        if (leagueCsv == null || leagueCsv.isEmpty()) {
            throw new IllegalArgumentException("leagueCsv must not be empty.");
        }

        Path leagueCsvPath = null;
        try {
            leagueCsvPath = Files.createTempFile("footballstock-league-catalog-", ".csv");
            leagueCsv.transferTo(leagueCsvPath);
            return importCatalog(leagueCsvPath);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read uploaded league CSV.", exception);
        } finally {
            deleteTemporaryFile(leagueCsvPath);
        }
    }

    /**
     * CSV 전체를 업로드 날짜의 카탈로그와 강도 묶음으로 저장한다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>CSV를 읽어 리그 번호 중복과 빈 파일을 거른다.</li>
     *   <li>{@code DOMESTIC_LEAGUE} 카탈로그를 이 파일 내용에 맞춘다({@code CompetitionCatalogSync.sync}).</li>
     *   <li>CSV의 모든 리그가 카탈로그에 저장됐는지 확인한다.</li>
     *   <li>CSV 전체의 최고 Opta 점수를 1.0 기준으로 삼아 리그마다 강도 스냅샷 후보를 만든다.</li>
     *   <li>같은 기준일 묶음이 이미 있으면 값이 같을 때만 재사용하고, 없으면 후보를 저장한다.</li>
     * </ol>
     * 기준일은 주입된 {@code Clock}의 날짜다. 같은 날 다른 내용으로 다시 올리면 저장 후 불변 규칙에 걸려 실패한다.
     *
     * @param leagueCsv 읽을 리그 목록 CSV 경로
     * @return 카탈로그 동기화 결과, 기준일, 이번에 저장한 강도 행 수(재사용이면 0)
     */
    @Transactional
    public LeagueImportResult importCatalog(Path leagueCsv) {
        Instant fetchedAt = clock.instant();
        // 강도 묶음의 기준일은 업로드 시각의 날짜다. 같은 날 다시 올리면 같은 묶음으로 본다.
        LocalDate sourceAsOfDate = LocalDate.ofInstant(fetchedAt, clock.getZone());
        List<LeagueData> leagueDataList = readLeagueData(leagueCsv);

        // 리그 CSV가 소유하는 대회 거래 기록과 분류를 먼저 맞춘다.
        List<CatalogEntry> entries = leagueDataList.parallelStream()
                .map(league -> new CatalogEntry(
                        league.leagueId(),
                        league.countryName(),
                        league.leagueName(),
                        league.playersStatistics(),
                        league.fixturesPlayersStatistics(),
                        CompetitionType.DOMESTIC_LEAGUE))
                .toList();
        CatalogSyncResult catalog = competitionCatalogSync.sync(
                Set.of(CompetitionType.DOMESTIC_LEAGUE), entries);

        // 모든 대회가 거래 기록에 저장됐는지 확인한다.
        validateCompetitionCatalog(leagueDataList);

        // 전체 Opta 목록의 최고점을 리그 강도 1.0 기준으로 사용한다.
        long topRatingMilli = leagueDataList.stream()
                .mapToLong(LeagueData::optaOverallRatingMilli)
                .max()
                .orElseThrow(() -> new IllegalStateException("League CSV contains no leagues."));
        List<LeagueStrengthSnapshot> candidates = leagueDataList.parallelStream()
                .map(league -> LeagueStrengthSnapshot.builder()
                        .source(SOURCE)
                        .leagueId(league.leagueId())
                        .sourceAsOfDate(sourceAsOfDate)
                        .leagueRank(league.optaRank())
                        .rawSourceScoreMilli(league.optaOverallRatingMilli())
                        .strengthMultiplierMilli(
                                leagueStrengthCalculator.domesticLeagueMultiplierMilli(
                                        league.optaOverallRatingMilli(), topRatingMilli))
                        .fetchedAt(fetchedAt)
                        .build())
                .toList();

        // 같은 업로드 날짜의 강도 묶음은 같은 값일 때만 재사용한다.
        List<LeagueStrengthSnapshot> existingSnapshots = snapshotRepository
                .findAllBySourceAndSourceAsOfDate(SOURCE, sourceAsOfDate);
        if (!existingSnapshots.isEmpty()) {
            validateExistingSnapshotSet(existingSnapshots, candidates);
            return new LeagueImportResult(catalog, sourceAsOfDate, 0);
        }

        snapshotRepository.saveAll(candidates);
        return new LeagueImportResult(catalog, sourceAsOfDate, candidates.size());
    }

    /** CSV 줄을 리그 값으로 바꾸고, 리그 번호 중복과 빈 파일을 거절한다. 호출: {@link #importCatalog(Path)}. */
    private List<LeagueData> readLeagueData(Path path) {
        List<LeagueData> leagues = CsvTable.read(path).parallelStream()
                .map(row -> new LeagueData(
                        row.positiveLong("api_football_league_id"),
                        row.positiveInt("opta_rank"),
                        row.required("country"),
                        row.required("league_name"),
                        row.milli("opta_overall_rating"),
                        row.requiredBoolean("players_statistics"),
                        row.requiredBoolean("fixtures_players_statistics")))
                .toList();

        Set<Long> leagueIds = new HashSet<>();
        for (LeagueData league : leagues) {
            if (!leagueIds.add(league.leagueId())) {
                throw new IllegalStateException(
                        "duplicate api_football_league_id=" + league.leagueId());
            }
        }
        if (leagues.isEmpty()) {
            throw new IllegalStateException("League CSV contains no leagues: " + path);
        }
        return leagues;
    }

    /** CSV의 모든 리그가 대회 카탈로그에 저장됐는지 확인한다. 하나라도 없으면 강도 스냅샷을 만들기 전에 실패시킨다. */
    private void validateCompetitionCatalog(List<LeagueData> leagues) {
        Set<Long> requestedIds = leagues.stream()
                .map(LeagueData::leagueId)
                .collect(Collectors.toSet());
        Set<Long> existingIds = competitionRepository.findAllById(requestedIds).stream()
                .map(Competition::getApiFootballLeagueId)
                .collect(Collectors.toSet());

        requestedIds.removeAll(existingIds);
        if (!requestedIds.isEmpty()) {
            throw new IllegalStateException(
                    "Competition catalog sync failed. missingLeagueIds=" + requestedIds);
        }
    }

    /** 같은 기준일에 이미 저장된 묶음이 이번 CSV와 같은 리그 집합인지 확인한다. 다르면 저장 후 불변 규칙(D41)에 걸려 실패시킨다. */
    private void validateExistingSnapshotSet(
            List<LeagueStrengthSnapshot> existingSnapshots,
            List<LeagueStrengthSnapshot> candidates
    ) {
        Map<Long, LeagueStrengthSnapshot> existingByLeagueId = existingSnapshots.stream()
                .collect(Collectors.toMap(LeagueStrengthSnapshot::getLeagueId, Function.identity()));
        Map<Long, LeagueStrengthSnapshot> candidateByLeagueId = candidates.stream()
                .collect(Collectors.toMap(LeagueStrengthSnapshot::getLeagueId, Function.identity()));

        if (!existingByLeagueId.keySet().equals(candidateByLeagueId.keySet())) {
            throw new IllegalStateException("Existing immutable snapshot differs for upload date.");
        }

        candidateByLeagueId.forEach((leagueId, candidate) ->
                validateExistingSnapshot(existingByLeagueId.get(leagueId), candidate));
    }

    /** 같은 리그의 기존 행과 이번 값(순위·원점수·환산율)이 같은지 확인한다. 하나라도 다르면 실패시킨다. */
    private void validateExistingSnapshot(
            LeagueStrengthSnapshot existing,
            LeagueStrengthSnapshot candidate
    ) {
        if (existing.getLeagueRank() != candidate.getLeagueRank()
                || existing.getRawSourceScoreMilli() != candidate.getRawSourceScoreMilli()
                || existing.getStrengthMultiplierMilli() != candidate.getStrengthMultiplierMilli()) {
            throw new IllegalStateException(
                    "Existing immutable snapshot differs. leagueId=" + candidate.getLeagueId());
        }
    }

    /** 업로드를 내려받았던 임시 파일을 지운다. 삭제 실패는 경고만 남기고 흐름을 막지 않는다. */
    private void deleteTemporaryFile(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            log.warn("Failed to delete temporary CSV: {}", path, exception);
        }
    }

    /**
     * 리그 CSV 한 줄 — 대회 카탈로그와 강도 스냅샷 양쪽에 필요한 값만 담는다.
     *
     * @param leagueId API-Football {@code league.id}
     * @param optaRank Opta 목록에서의 순위
     * @param countryName 국가 이름
     * @param leagueName 리그 이름
     * @param optaOverallRatingMilli Opta power rating × 1,000
     * @param playersStatistics 선수 통계 제공 여부 (CSV {@code players_statistics})
     * @param fixturesPlayersStatistics 경기별 선수 통계 제공 여부 (CSV {@code fixtures_players_statistics})
     */
    private record LeagueData(
            long leagueId,
            int optaRank,
            String countryName,
            String leagueName,
            long optaOverallRatingMilli,
            boolean playersStatistics,
            boolean fixturesPlayersStatistics
    ) {
    }

    /**
     * 리그 CSV 업로드 결과 — 관리자 응답으로 그대로 나간다.
     *
     * @param catalog 대회 카탈로그·분류 동기화 결과
     * @param sourceAsOfDate 이번 강도 묶음의 기준일
     * @param strengthRows 이번에 저장한 강도 행 수. 같은 기준일 묶음을 재사용했으면 0
     */
    public record LeagueImportResult(
            CatalogSyncResult catalog,
            LocalDate sourceAsOfDate,
            int strengthRows
    ) {
    }
}
