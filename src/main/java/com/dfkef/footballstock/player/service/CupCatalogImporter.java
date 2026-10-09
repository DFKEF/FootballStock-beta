package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.domain.CompetitionType;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogEntry;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogSyncResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * 컵 CSV로 대회 카탈로그와 분류를 저장한다.
 * <p>
 * 리그 CSV가 소유한 {@code DOMESTIC_LEAGUE}를 뺀 모든 분류를 이 CSV가 소유한다. 리그 강도 스냅샷은 만들지 않는다.
 * <b>호출하는 곳</b> — {@code AdminPlayerController.importCups}({@code POST /api/admin/players/imports/cups}).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CupCatalogImporter {

    private final CompetitionCatalogSync competitionCatalogSync;

    /**
     * 업로드한 컵 CSV를 임시 파일로 내린 뒤 {@link #importCatalog(Path)}에 넘긴다.
     * <p>
     * 임시 파일은 성공·실패와 관계없이 지우고, 삭제가 실패하면 경고만 남긴다.
     * <b>호출하는 곳</b> — {@code AdminPlayerController.importCups}.
     *
     * @param cupCsv 관리자가 올린 컵 대회 목록 CSV
     * @return 추가·갱신·삭제 건수와, 강도 스냅샷 때문에 남겨 둔 대회 번호
     */
    @Transactional
    public CatalogSyncResult importCatalog(MultipartFile cupCsv) {
        if (cupCsv == null || cupCsv.isEmpty()) {
            throw new IllegalArgumentException("cupCsv must not be empty.");
        }

        Path cupCsvPath = null;
        try {
            cupCsvPath = Files.createTempFile("footballstock-cup-catalog-", ".csv");
            cupCsv.transferTo(cupCsvPath);
            return importCatalog(cupCsvPath);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to read uploaded cup CSV.", exception);
        } finally {
            deleteTemporaryFile(cupCsvPath);
        }
    }

    /**
     * CSV를 읽어 {@code DOMESTIC_LEAGUE}를 뺀 분류 전체를 이 파일 내용에 맞춘다.
     *
     * @param cupCsv 읽을 컵 대회 목록 CSV 경로
     * @return 대회 카탈로그·분류 동기화 결과
     */
    @Transactional
    public CatalogSyncResult importCatalog(Path cupCsv) {
        List<CatalogEntry> entries = readEntries(cupCsv);
        Set<CompetitionType> ownedTypes = EnumSet.allOf(CompetitionType.class);
        ownedTypes.remove(CompetitionType.DOMESTIC_LEAGUE);
        return competitionCatalogSync.sync(ownedTypes, entries);
    }

    /** CSV 줄을 대회 값으로 바꾸고, 리그 번호 중복과 빈 파일을 거절한다. */
    private List<CatalogEntry> readEntries(Path path) {
        List<CatalogEntry> entries = CsvTable.read(path).parallelStream()
                .map(this::toCatalogEntry)
                .toList();

        Set<Long> leagueIds = new HashSet<>();
        for (CatalogEntry entry : entries) {
            if (!leagueIds.add(entry.leagueId())) {
                throw new IllegalStateException(
                        "duplicate api_football_league_id=" + entry.leagueId());
            }
        }
        if (entries.isEmpty()) {
            throw new IllegalStateException("Cup CSV contains no competitions: " + path);
        }
        return entries;
    }

    /** 한 줄을 대회 값으로 바꾼다. 분류 이름이 {@code CompetitionType}에 없거나 {@code DOMESTIC_LEAGUE}면 줄 번호와 함께 거절한다. */
    private CatalogEntry toCatalogEntry(CsvTable.Row row) {
        String competitionTypeValue = row.required("competition_type");
        CompetitionType competitionType;
        try {
            competitionType = CompetitionType.valueOf(competitionTypeValue);
        } catch (IllegalArgumentException exception) {
            throw row.error("invalid competition_type=" + competitionTypeValue);
        }
        if (competitionType == CompetitionType.DOMESTIC_LEAGUE) {
            throw row.error("DOMESTIC_LEAGUE belongs to league CSV");
        }

        return new CatalogEntry(
                row.positiveLong("api_football_league_id"),
                row.required("country_name"),
                row.required("api_football_cup_name"),
                row.requiredBoolean("players_statistics"),
                row.requiredBoolean("fixtures_players"),
                competitionType);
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
}
