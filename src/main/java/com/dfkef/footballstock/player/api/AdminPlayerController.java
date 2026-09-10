package com.dfkef.footballstock.player.api;

import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.ApiFootballPlayerStatsProvider;
import com.dfkef.footballstock.player.service.CompetitionImporter;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.ManualListingService;
import com.dfkef.footballstock.player.service.OptaSnapshotImporter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

/** 관리자용 선수 상장·봇 강도 조절 API (§9.1). */
@RestController
@RequestMapping("/api/admin/players")
@RequiredArgsConstructor
@Validated
@Tag(name = "관리자 - 선수", description = "대회 데이터 가져오기와 선수 상장·봇 강도 관리")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminPlayerController {

    private final ListingService listingService;
    private final ManualListingService manualListingService;
    private final ApiFootballPlayerStatsProvider apiFootballPlayerStatsProvider;
    private final ApiFootballListingDataProvider apiFootballListingDataProvider;
    private final CompetitionImporter competitionImporter;
    private final OptaSnapshotImporter optaSnapshotImporter;

    /**
     * API-Football 대회 카탈로그를 운영 DB로 가져온다.
     *
     * @return 새로 저장한 대회 수
     */
    @PostMapping("/imports/competitions")
    @Operation(summary = "대회 목록 가져오기", description = "API-Football 대회 카탈로그를 운영 DB에 저장합니다.")
    public int importCompetitions() {
        return competitionImporter.importCompetitions();
    }

    /**
     * 관리자가 올린 Opta 원본 CSV와 승인 crosswalk CSV를 불변 스냅샷으로 가져온다.
     * 두 파일은 임포트하는 동안에만 임시 파일로 사용하며 서버 파일 경로를 외부에 노출하지 않는다.
     *
     * @param optaCsv Opta 원본 CSV
     * @param approvedCrosswalkCsv 승인된 Opta·API-Football 리그 매핑 CSV
     * @return 새로 저장한 리그 강도 스냅샷 수
     */
    @PostMapping(value = "/imports/opta-snapshot", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Opta 스냅샷 업로드", description = "Opta 원본 CSV와 승인된 리그 매핑 CSV를 함께 업로드합니다.")
    public int importOptaSnapshot(
            @RequestPart("optaCsv") MultipartFile optaCsv,
            @RequestPart("approvedCrosswalkCsv") MultipartFile approvedCrosswalkCsv
    ) {
        return optaSnapshotImporter.importSnapshot(optaCsv, approvedCrosswalkCsv);
    }

    /**
     * 관리자가 상장 전에 확인할 선수 정보를 가져온다.
     *
     * @param playerId API-Football {@code player.id}
     * @param marketValueEurM 관리자 입력 몸값(백만 유로 단위)
     * @return API-Football 표시 정보와 관리자 입력 몸값을 합친 상장 요청
     */
    @PostMapping("/list-player/get-profile")
    @Operation(summary = "상장 전 선수 정보 조회", description = "API-Football 선수 ID와 관리자 입력 몸값으로 확인용 상장 요청을 만듭니다.")
    public ListingRequest getPlayerInfo(
            @RequestParam @Positive long playerId,
            @RequestParam @Positive int marketValueEurM
    ) {
        return listingService.getListingRequest(
                playerId, marketValueEurM, apiFootballListingDataProvider);
    }

    /**
     * 선수를 신규 상장한다.
     *
     * @param request API-Football 선수 ID·표시 정보·몸값
     * @return 생성된 선수 ID
     */
    @PostMapping("/list-player")
    @Operation(summary = "선수 상장", description = "관리자가 확인한 선수 정보로 신규 종목을 상장합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    public long listPlayer(@Valid @RequestBody ListingRequest request) {
        return listingService.listPlayer(
                request, apiFootballPlayerStatsProvider,
                apiFootballListingDataProvider);
    }

    /**
     * 개발자 모드에서 관리자가 입력한 데이터만으로 선수를 신규 상장한다.
     *
     * @param request 선수 기본 정보와 상장 계산에 필요한 과거 데이터
     * @return 생성된 선수 ID
     */
    @PostMapping("/list-player/manual")
    @Operation(
            summary = "수동 선수 상장",
            description = "외부 API를 호출하지 않고 관리자가 입력한 선수·시즌·팀·경기 데이터로 종목을 상장합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    public long listPlayerByManual(@Valid @RequestBody ManualListingRequest request) {
        return manualListingService.listPlayer(request);
    }

    /**
     * 선수별 봇 참여 강도를 변경한다.
     *
     * @param id 대상 선수 ID
     * @param value {@code HIGH}, {@code LOW}, {@code OFF} 중 하나
     */
    @PatchMapping("/{id}/bot-intensity")
    @Operation(summary = "봇 참여 강도 변경", description = "선수별 봇 참여 강도를 HIGH, LOW 또는 OFF로 변경합니다.")
    public void changeBotIntensity(@PathVariable long id, @RequestParam String value) {
        listingService.changeBotIntensity(id, value);
    }
}
