package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.domain.Competition;
import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.repository.LeagueStrengthSnapshotRepository;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

/** Opta 원본 CSV와 승인된 crosswalk를 리그 강도 스냅샷으로 임포트한다. */
@Component
@RequiredArgsConstructor
@Slf4j
public class OptaSnapshotImporter {

    private static final String SOURCE = "OPTA";

    private final CompetitionRepository competitionRepository;
    private final LeagueStrengthCalculator leagueStrengthCalculator;
    private final LeagueStrengthSnapshotRepository leagueStrengthSnapshotRepository;
    private final Clock clock;

    /**
     * 업로드된 Opta 원본과 승인 crosswalk를 임시 파일에 옮긴 뒤 스냅샷으로 가져온다.
     * 임포트 성공 여부와 관계없이 임시 파일은 메서드가 끝날 때 삭제한다.
     *
     * @param optaCsv Opta 원본 CSV
     * @param approvedCrosswalkCsv 승인된 Opta·API-Football 리그 매핑 CSV
     * @return 새로 저장한 스냅샷 수
     */
    public int importSnapshot(MultipartFile optaCsv, MultipartFile approvedCrosswalkCsv) {
        validateUploadedCsv(optaCsv, "optaCsv");
        validateUploadedCsv(approvedCrosswalkCsv, "approvedCrosswalkCsv");

        Path optaCsvPath = null;
        Path approvedCrosswalkCsvPath = null;
        try {
            // 기존 Path 기반 CSV 파서를 재사용하기 위해 요청 파일을 통제된 임시 경로에 복사한다.
            optaCsvPath = Files.createTempFile("footballstock-opta-", ".csv");
            approvedCrosswalkCsvPath = Files.createTempFile("footballstock-crosswalk-", ".csv");
            optaCsv.transferTo(optaCsvPath);
            approvedCrosswalkCsv.transferTo(approvedCrosswalkCsvPath);
            return importSnapshot(optaCsvPath, approvedCrosswalkCsvPath);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read uploaded Opta CSV files.", exception);
        } finally {
            deleteTemporaryFile(optaCsvPath);
            deleteTemporaryFile(approvedCrosswalkCsvPath);
        }
    }

    /**
     * 서버 내부에서 준비한 두 CSV 경로를 직접 임포트한다.
     * 업로드 진입점도 임시 파일을 만든 뒤 이 메서드의 기존 파싱·저장 흐름을 사용한다.
     *
     * @param optaCsv Opta 원본 CSV 경로
     * @param approvedCrosswalkCsv 승인된 Opta·API-Football 리그 매핑 CSV 경로
     * @return 새로 저장한 스냅샷 수
     */
    public int importSnapshot(Path optaCsv, Path approvedCrosswalkCsv) {
        Map<String, OptaLeague> optaLeagues = readOptaLeagues(optaCsv);
        LocalDate sourceAsOfDate = singleAsOfDate(optaLeagues.values());

        long topScoreMilli = optaLeagues.values().stream()
                .mapToLong(OptaLeague::scoreMilli)
                .max()
                .orElseThrow(() -> new IllegalStateException("Opta CSV contains no leagues."));

        Instant fetchedAt = clock.instant();
        if (sourceAsOfDate.isAfter(LocalDate.ofInstant(fetchedAt, ZoneOffset.UTC))) {
            throw new IllegalStateException(
                    "Opta source_as_of_date is after fetched_at. sourceAsOfDate=" + sourceAsOfDate);
        }

        List<ApprovedMapping> mappings =
                readApprovedMappings(approvedCrosswalkCsv, optaLeagues, sourceAsOfDate);
        validateCompetitionCatalog(mappings);

        Map<Long, LeagueStrengthSnapshot> existingSnapshots = leagueStrengthSnapshotRepository
                .findAllBySourceAndSourceAsOfDate(SOURCE, sourceAsOfDate)
                .stream()
                .collect(java.util.stream.Collectors.toMap(
                        LeagueStrengthSnapshot::getLeagueId,
                        snapshot -> snapshot));

        List<LeagueStrengthSnapshot> candidates = mappings.parallelStream()
                .map(mapping -> {
                    OptaLeague league = optaLeagues.get(mapping.optaLeagueId());
                    return LeagueStrengthSnapshot.builder()
                            .source(SOURCE)
                            .leagueId(mapping.apiFootballLeagueId())
                            .sourceAsOfDate(sourceAsOfDate)
                            .leagueRank(league.rank())
                            .rawSourceScoreMilli(league.scoreMilli())
                            .strengthMultiplierMilli(
                                    leagueStrengthCalculator.domesticLeagueMultiplierMilli(
                                            league.scoreMilli(), topScoreMilli))
                            .fetchedAt(fetchedAt)
                            .build();
                })
                .toList();

        candidates.forEach(candidate -> validateExistingSnapshot(
                existingSnapshots.get(candidate.getLeagueId()), candidate));
        List<LeagueStrengthSnapshot> snapshots = candidates.stream()
                .filter(candidate -> !existingSnapshots.containsKey(candidate.getLeagueId()))
                .toList();

        if (!snapshots.isEmpty()) {
            leagueStrengthSnapshotRepository.saveAll(snapshots);
        }
        return snapshots.size();
    }

    private void validateUploadedCsv(MultipartFile file, String fieldName) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be empty.");
        }
    }

    private void deleteTemporaryFile(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            // 정리 실패가 이미 끝난 임포트 결과나 원래 예외를 덮어쓰지 않게 경고만 남긴다.
            log.warn("Failed to delete temporary CSV: {}", path, exception);
        }
    }

    private void validateExistingSnapshot(
            LeagueStrengthSnapshot existing,
            LeagueStrengthSnapshot candidate
    ) {
        if (existing == null) {
            return;
        }
        if (existing.getLeagueRank() != candidate.getLeagueRank()
                || existing.getRawSourceScoreMilli() != candidate.getRawSourceScoreMilli()
                || existing.getStrengthMultiplierMilli() != candidate.getStrengthMultiplierMilli()) {
            throw new IllegalStateException(
                    "Existing immutable snapshot differs. leagueId=" + candidate.getLeagueId());
        }
    }

    private Map<String, OptaLeague> readOptaLeagues(Path path) {
        Map<String, OptaLeague> leagues = readCsv(path).parallelStream()
                .map(row -> {
                    String optaLeagueId = row.required("opta_league_id");
                    return Map.entry(optaLeagueId, new OptaLeague(
                            LocalDate.parse(row.required("as_of_date")),
                            row.positiveInt("rank"),
                            milli(row.required("overall_rating"), row),
                            optaLeagueId
                    ));
                })
                .collect(Collectors.toConcurrentMap(
                        Map.Entry::getKey,
                        Map.Entry::getValue,
                        (existing, duplicate) -> {
                            throw new IllegalStateException(
                                    "duplicate opta_league_id=" + existing.optaLeagueId());
                        }));

        if (leagues.isEmpty()) {
            throw new IllegalStateException("Opta CSV contains no leagues: " + path);
        }
        return leagues;
    }

    private List<ApprovedMapping> readApprovedMappings(
            Path path,
            Map<String, OptaLeague> optaLeagues,
            LocalDate sourceAsOfDate
    ) {
        Set<String> mappedOptaIds = ConcurrentHashMap.newKeySet();
        Set<Long> mappedApiIds = ConcurrentHashMap.newKeySet();

        List<ApprovedMapping> mappings = readCsv(path).parallelStream()
                .filter(row -> !row.value("api_football_league_id").isBlank())
                .map(row -> {
                    String optaLeagueId = row.required("opta_league_id");
                    OptaLeague league = optaLeagues.get(optaLeagueId);
                    if (league == null) {
                        throw row.error(
                                "opta_league_id is missing from Opta CSV: " + optaLeagueId);
                    }
                    if (!sourceAsOfDate.equals(LocalDate.parse(row.required("as_of_date")))
                            || league.rank() != row.positiveInt("opta_rank")
                            || league.scoreMilli()
                            != milli(row.required("opta_overall_rating"), row)) {
                        throw row.error(
                                "crosswalk row does not match the Opta snapshot: " + optaLeagueId);
                    }

                    long apiLeagueId = row.positiveLong("api_football_league_id");
                    if (!mappedOptaIds.add(optaLeagueId)) {
                        throw row.error("duplicate approved opta_league_id=" + optaLeagueId);
                    }
                    if (!mappedApiIds.add(apiLeagueId)) {
                        throw row.error(
                                "duplicate approved api_football_league_id=" + apiLeagueId);
                    }
                    return new ApprovedMapping(optaLeagueId, apiLeagueId);
                })
                .toList();

        if (mappings.isEmpty()) {
            throw new IllegalStateException("Crosswalk contains no approved mappings: " + path);
        }
        return mappings;
    }

    private void validateCompetitionCatalog(List<ApprovedMapping> mappings) {
        Set<Long> requestedIds = mappings.stream()
                .map(ApprovedMapping::apiFootballLeagueId)
                .collect(java.util.stream.Collectors.toSet());
        Set<Long> existingIds = competitionRepository.findAllById(requestedIds).stream()
                .map(Competition::getApiFootballLeagueId)
                .collect(java.util.stream.Collectors.toSet());

        requestedIds.removeAll(existingIds);
        if (!requestedIds.isEmpty()) {
            throw new IllegalStateException(
                    "API-Football competitions must be imported first. missingLeagueIds=" + requestedIds);
        }
    }

    private LocalDate singleAsOfDate(Iterable<OptaLeague> leagues) {
        Set<LocalDate> dates = new HashSet<>();
        leagues.forEach(league -> dates.add(league.asOfDate()));
        if (dates.size() != 1) {
            throw new IllegalStateException("Opta CSV must contain exactly one as_of_date: " + dates);
        }
        return dates.iterator().next();
    }

    private long milli(String value, CsvRow row) {
        try {
            return new BigDecimal(value)
                    .movePointRight(3)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();
        } catch (NumberFormatException | ArithmeticException exception) {
            throw row.error("invalid rating=" + value, exception);
        }
    }

    private List<CsvRow> readCsv(Path path) {
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            if (lines.isEmpty()) {
                throw new IllegalStateException("CSV is empty: " + path);
            }

            List<String> headers = parseCsvLine(lines.getFirst(), path, 1);
            if (!headers.isEmpty()) {
                headers.set(0, headers.getFirst().replace("\uFEFF", ""));
            }
            if (new HashSet<>(headers).size() != headers.size()) {
                throw new IllegalStateException("CSV contains duplicate headers: " + path);
            }

            return IntStream.range(1, lines.size())
                    .parallel()
                    .filter(index -> !lines.get(index).isBlank())
                    .mapToObj(index -> {
                        List<String> values = parseCsvLine(lines.get(index), path, index + 1);
                        if (values.size() != headers.size()) {
                            throw new IllegalStateException(
                                    "CSV column count mismatch: " + path + ":" + (index + 1));
                        }

                        Map<String, String> columns = new HashMap<>();
                        IntStream.range(0, headers.size())
                                .forEach(column -> columns.put(headers.get(column), values.get(column)));
                        return new CsvRow(path, index + 1, columns);
                    })
                    .toList();
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read CSV: " + path, exception);
        }
    }

    private List<String> parseCsvLine(String line, Path path, int lineNumber) {
        // ponytail: 현재 export처럼 레코드가 한 줄인 CSV만 지원한다. multiline 필드가 생기면 CSV 라이브러리로 교체한다.
        List<String> values = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        boolean quoted = false;

        for (int index = 0; index < line.length(); index++) {
            char current = line.charAt(index);
            if (current == '"') {
                if (quoted && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                    value.append('"');
                    index++;
                } else {
                    quoted = !quoted;
                }
            } else if (current == ',' && !quoted) {
                values.add(value.toString());
                value.setLength(0);
            } else {
                value.append(current);
            }
        }

        if (quoted) {
            throw new IllegalStateException("Unclosed CSV quote: " + path + ":" + lineNumber);
        }
        values.add(value.toString());
        return values;
    }

    private record OptaLeague(
            LocalDate asOfDate,
            int rank,
            long scoreMilli,
            String optaLeagueId
    ) {
    }

    private record ApprovedMapping(String optaLeagueId, long apiFootballLeagueId) {
    }

    private record CsvRow(Path path, int lineNumber, Map<String, String> columns) {

        private String value(String name) {
            if (!columns.containsKey(name)) {
                throw error("missing CSV header=" + name);
            }
            return columns.get(name).trim();
        }

        private String required(String name) {
            String value = value(name);
            if (value.isBlank()) {
                throw error("blank CSV value=" + name);
            }
            return value;
        }

        private int positiveInt(String name) {
            try {
                int value = Integer.parseInt(required(name));
                if (value <= 0) {
                    throw error("CSV value must be positive: " + name + "=" + value);
                }
                return value;
            } catch (NumberFormatException exception) {
                throw error("invalid integer: " + name, exception);
            }
        }

        private long positiveLong(String name) {
            try {
                long value = Long.parseLong(required(name));
                if (value <= 0) {
                    throw error("CSV value must be positive: " + name + "=" + value);
                }
                return value;
            } catch (NumberFormatException exception) {
                throw error("invalid long: " + name, exception);
            }
        }

        private IllegalStateException error(String message) {
            return new IllegalStateException(message + " at " + path + ":" + lineNumber);
        }

        private IllegalStateException error(String message, Exception cause) {
            return new IllegalStateException(
                    message + " at " + path + ":" + lineNumber, cause);
        }
    }
}
