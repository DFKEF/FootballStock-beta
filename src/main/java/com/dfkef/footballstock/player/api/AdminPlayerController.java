package com.dfkef.footballstock.player.api;

import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.service.CompetitionImporter;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.OptaSnapshotImporter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.nio.file.Path;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/** 관리자용 선수 상장·봇 강도 조절 API (§9.1). */
@RestController
@RequestMapping("/api/admin/players")
@RequiredArgsConstructor
@Validated
public class AdminPlayerController {

    private final ListingService listingService;
    private final CompetitionImporter competitionImporter;
    private final OptaSnapshotImporter optaSnapshotImporter;

    /**
     * API-Football 대회 카탈로그를 운영 DB로 가져온다.
     *
     * @return 새로 저장한 대회 수
     */
    @PostMapping("/imports/competitions")
    public int importCompetitions() {
        return competitionImporter.importCompetitions();
    }

    /**
     * 서버에 준비된 Opta 원본 CSV와 승인 crosswalk CSV를 불변 스냅샷으로 가져온다.
     *
     * @param optaCsvPath              서버 로컬 Opta CSV 경로
     * @param approvedCrosswalkCsvPath 서버 로컬 승인 crosswalk CSV 경로
     * @return 새로 저장한 리그 강도 스냅샷 수
     */
    @PostMapping("/imports/opta-snapshot")
    public int importOptaSnapshot(
            @RequestParam String optaCsvPath,
            @RequestParam String approvedCrosswalkCsvPath
    ) {
        return optaSnapshotImporter.importSnapshot(
                Path.of(optaCsvPath),
                Path.of(approvedCrosswalkCsvPath)
        );
    }

    /**
     * 관리자가 상장 전에 확인할 선수 정보를 가져온다.
     *
     * @param playerId API-Football {@code player.id}
     * @param marketValueEurM 관리자 입력 몸값(백만 유로 단위)
     * @return API-Football 표시 정보와 관리자 입력 몸값을 합친 상장 요청
     */
    @PostMapping("/list-player/get-profile")
    public ListingRequest getPlayerInfo(
            @RequestParam @Positive long playerId,
            @RequestParam @Positive int marketValueEurM
    ) {
        return listingService.getListingRequest(playerId, marketValueEurM);
    }

    /**
     * 선수를 신규 상장한다.
     *
     * @param request API-Football 선수 ID·표시 정보·몸값
     * @return 생성된 선수 ID
     */
    @PostMapping("/list-player")
    @ResponseStatus(HttpStatus.CREATED)
    public long listPlayer(@Valid @RequestBody ListingRequest request) {
        return listingService.listPlayer(request);
    }

    /**
     * 선수별 봇 참여 강도를 변경한다.
     *
     * @param id 대상 선수 ID
     * @param value {@code HIGH}, {@code LOW}, {@code OFF} 중 하나
     */
    @PatchMapping("/{id}/bot-intensity")
    public void changeBotIntensity(@PathVariable long id, @RequestParam String value) {
        listingService.changeBotIntensity(id, value);
    }
}
