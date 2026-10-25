package com.dfkef.footballstock.player.api;

import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.dto.AdminPlayerResponse;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.market.service.MarketQueryService;
import com.dfkef.footballstock.player.dto.ManualListingRequest;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.player.provider.ApiFootballListingDataProvider;
import com.dfkef.footballstock.player.provider.ApiFootballPlayerStatsProvider;
import com.dfkef.footballstock.player.repository.CompetitionRepository;
import com.dfkef.footballstock.player.service.CompetitionCatalogSync.CatalogSyncResult;
import com.dfkef.footballstock.player.service.CupCatalogImporter;
import com.dfkef.footballstock.player.service.LeagueCatalogImporter;
import com.dfkef.footballstock.player.service.LeagueCatalogImporter.LeagueImportResult;
import com.dfkef.footballstock.player.service.ListingService;
import com.dfkef.footballstock.player.service.ManualListingService;
import com.dfkef.footballstock.player.service.PlayerService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.List;
import java.util.Map;

/** 관리자용 선수 상장·봇 강도 조절 API (§9.1). */
@RestController
@RequestMapping("/api/admin/players")
@RequiredArgsConstructor
@Tag(name = "관리자 - 선수", description = "대회 데이터 가져오기와 선수 상장·봇 강도 관리")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminPlayerController {

    private final ListingService listingService;
    private final ManualListingService manualListingService;
    private final ApiFootballPlayerStatsProvider apiFootballPlayerStatsProvider;
    private final ApiFootballListingDataProvider apiFootballListingDataProvider;
    private final CompetitionRepository competitionRepository;
    private final LeagueCatalogImporter leagueCatalogImporter;
    private final CupCatalogImporter cupCatalogImporter;
    private final PlayerService playerService;
    private final MarketQueryService marketQueryService;
    private final AccountTransactionService accountTransactionService;

    /** 선수 기본 정보, 오늘 체결량, 국고 잔여 주식을 합쳐 관리자 종목 목록을 만든다. */
    @GetMapping({"", "/"})
    @Operation(summary = "관리자 종목 목록 조회", description = "봇 강도·UTC 오늘 체결량·국고 잔여 주식을 포함합니다.")
    public List<AdminPlayerResponse.Player> getPlayers() {
        List<AdminPlayerResponse.PlayerInfo> playerInfoList = playerService.getAdminPlayerInfo();
        List<Long> playerIdList = playerInfoList.stream()
                .map(info -> info.player().id())
                .toList();
        Map<Long, Long> todayVolumeMap = marketQueryService.getTodayVolumes(playerIdList);
        Map<Long, Long> treasurySharesMap = accountTransactionService.getTreasuryShares(playerIdList);

        return playerInfoList.stream()
                .map(info -> new AdminPlayerResponse.Player(
                        info.player(),
                        info.externalPlayerId(),
                        info.botIntensity(),
                        todayVolumeMap.getOrDefault(info.player().id(), 0L),
                        treasurySharesMap.getOrDefault(info.player().id(), 0L)))
                .toList();
    }

    /** 저장된 대회와 최신 Opta 강도 묶음의 임포트 현황을 조회한다. */
    @GetMapping("/imports/status")
    @Operation(summary = "임포트 현황 조회", description = "대회 카탈로그 수와 최신 Opta 묶음의 기준일·리그 수를 반환합니다.")
    public AdminPlayerResponse.ImportStatus getImportStatus() {
        var latestDate = leagueCatalogImporter.latestSnapshotDate();
        return new AdminPlayerResponse.ImportStatus(
                competitionRepository.count(),
                latestDate,
                leagueCatalogImporter.countSnapshots(latestDate));
    }

    /**
     * 리그 목록 CSV로 대회 거래 기록·분류·강도 스냅샷을 가져온다.
     * <p>
     * 위임: {@code LeagueCatalogImporter.importCatalog}. 업로드한 날짜가 강도 묶음의 기준일이 된다.
     *
     * @param leagueCsv Opta 순위와 지원 여부가 담긴 리그 목록 CSV
     * @return 카탈로그 동기화 결과와 이번에 저장한 강도 행 수
     */
    @PostMapping(value = "/imports/leagues", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "리그 대회 목록 업로드",
            description = "Opta Ranking & Support League List CSV 한 파일을 업로드합니다.")
    public LeagueImportResult importLeagues(@RequestPart("leagueCsv") MultipartFile leagueCsv) {
        return leagueCatalogImporter.importCatalog(leagueCsv);
    }

    /**
     * 컵 목록 CSV로 대회 거래 기록과 분류를 가져온다.
     * <p>
     * 위임: {@code CupCatalogImporter.importCatalog}. 리그 CSV가 소유한 {@code DOMESTIC_LEAGUE}는 이 파일에 넣을 수 없다.
     *
     * @param cupCsv 지원 컵 대회 목록 CSV
     * @return 추가·갱신·삭제 건수와, 강도 스냅샷 때문에 남겨 둔 대회 번호
     */
    @PostMapping(value = "/imports/cups", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "컵 대회 목록 업로드",
            description = "Supported CUP Competitions CSV 한 파일을 업로드합니다.")
    public CatalogSyncResult importCups(@RequestPart("cupCsv") MultipartFile cupCsv) {
        return cupCatalogImporter.importCatalog(cupCsv);
    }

    /**
     * 관리자가 상장 전에 확인할 선수 정보를 가져온다.
     *
     * @param playerId API-Football {@code player.id}
     * @param marketValueEurK 관리자 입력 몸값(천 유로 단위, 최소 10k)
     * @param selectedTeamId 관리자 선택 외부 팀 ID. 생략하면 자동 판정
     * @return API-Football 표시 정보와 관리자 입력 몸값을 합친 상장 요청
     */
    @PostMapping("/list-player/get-profile")
    @Operation(summary = "상장 전 선수 정보 조회", description = "API-Football 선수 ID와 관리자 입력 몸값으로 확인용 상장 요청을 만듭니다.")
    public ListingRequest getPlayerInfo(
            @RequestParam @Positive long playerId,
            @RequestParam @Min(10) int marketValueEurK,
            @RequestParam(required = false) @Positive Long selectedTeamId
    ) {
        return selectedTeamId == null
                ? listingService.getListingRequest(playerId, marketValueEurK, apiFootballListingDataProvider)
                : listingService.getListingRequest(playerId, marketValueEurK, selectedTeamId, apiFootballListingDataProvider);
    }

    /** 자동 판정과 관리자 선택에 사용할 현재 지원 클럽 후보를 조회한다. 조회 실패는 후보 없음으로 바꾸지 않는다. */
    @GetMapping("/current-club-candidates")
    @Operation(summary = "현재 클럽 후보 조회", description = "현재 명단을 확인한 후보와 같은 구단 Opta·다른 구단 이적 판정 결과를 반환합니다.")
    public AdminPlayerResponse.CurrentClubCandidates getCurrentClubCandidates(
            @RequestParam @Positive long externalPlayerId) {
        return apiFootballListingDataProvider.fetchCurrentClubCandidates(externalPlayerId);
    }

    /** 기존 선수의 관리자 선택을 재검증하고 현재 프로필만 변경한다. 상장 동결값·자산은 유지한다. */
    @PatchMapping("/{id}/current-club")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "현재 클럽 선택", description = "현재 검증된 후보 중 선택한 팀으로 기존 선수 프로필·팀 리그를 변경합니다.")
    public void changeCurrentClub(@PathVariable @Positive long id,
                                  @RequestParam @Positive long externalTeamId) {
        listingService.changeCurrentClub(id, externalTeamId, apiFootballListingDataProvider);
    }

    /**
     * 저장 없이 상장 계산과 항목별 검사를 확인한다.
     * {@code statReviews}의 원본과 처리 상태를 표시하고, 선택한 항목의 {@code statDecisions}로 다시 요청한다.
     */
    @PostMapping("/list-player/preview")
    @Operation(summary = "선수 상장 미리보기", description = "E[S]₀·D와 시즌별 검사·statReviews를 저장 없이 반환합니다. "
            + "미결정 평점은 valid=false, 최종 계산값 null입니다. statDecisions의 "
            + "USE_NEUTRAL_RATING(6500 적용) 또는 EXCLUDE 선택을 같은 요청에 담아 재검사합니다.")
    public AdminPlayerResponse.ListingPreview previewListing(@Valid @RequestBody ListingRequest request) {
        return listingService.previewListing(
                request, apiFootballPlayerStatsProvider, apiFootballListingDataProvider);
    }

    /**
     * 선수를 신규 상장한다.
     *
     * @param request API-Football 선수 ID·표시 정보·몸값
     * @return 생성된 선수 ID, 미분류 대회 경고와 원본 통계의 검토·처리 결과
     */
    @PostMapping("/list-player")
    @Operation(summary = "선수 상장", description = "현재 자료로 statDecisions를 재검증해 상장합니다. "
            + "평점 선택이 필요하면 LISTING_REVIEW_REQUIRED(422), 잘못된 선택은 "
            + "INVALID_LISTING_STAT_DECISION(400), 계산 자료 부족은 LISTING_DATA_INSUFFICIENT(422)를 반환합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminPlayerResponse.ListingResult listPlayer(@Valid @RequestBody ListingRequest request) {
        return listingService.listPlayer(
                request, apiFootballPlayerStatsProvider,
                apiFootballListingDataProvider);
    }

    /**
     * 개발자 모드에서 관리자가 입력한 데이터만으로 선수를 신규 상장한다.
     *
     * @param request 선수 기본 정보와 상장 계산에 필요한 과거 데이터
     * @param teamSeasonFixturesCsv 팀·시즌별 경기 목록 CSV
     * @return 생성된 선수 ID, 미분류 대회 경고와 원본 통계의 검토·처리 결과
     */
    @PostMapping(value = "/list-player/manual", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(
            summary = "수동 선수 상장",
            description = "선수·시즌·팀 데이터 JSON과 팀·시즌 경기 CSV로 외부 API 없이 상장합니다. "
                    + "request.listingRequest.statDecisions에 평점 선택을 전달하며 일반 상장과 같은 검토 정책을 적용합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    public AdminPlayerResponse.ListingResult listPlayerByManual(
            @Valid @RequestPart("request") ManualListingRequest request,
            @RequestPart("teamSeasonFixturesCsv") MultipartFile teamSeasonFixturesCsv
    ) {
        return manualListingService.listPlayer(request, teamSeasonFixturesCsv);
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

    /** 선수의 신규 주문 가능 상태를 변경한다. 정지할 때는 사유({@code reason})를 함께 남길 수 있다. */
    @PatchMapping("/{id}/trading-status")
    @Operation(summary = "선수 거래정지·재개", description = "선수 거래 상태를 LISTED 또는 SUSPENDED로 변경합니다.")
    public void changeTradingStatus(@PathVariable long id, @RequestParam String value,
                                    @RequestParam(required = false) String reason) {
        listingService.changeTradingStatus(id, value, reason);
    }
}
