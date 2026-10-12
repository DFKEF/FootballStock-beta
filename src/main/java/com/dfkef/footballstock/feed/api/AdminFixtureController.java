package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.dto.ApiFootballFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.FixtureDraft;
import com.dfkef.footballstock.feed.dto.ManualFixtureRegisterRequest;
import com.dfkef.footballstock.feed.dto.AdminFixtureResponse;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.service.APIbasedSyncService;
import com.dfkef.footballstock.feed.service.FixtureSettlementService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.feed.service.ManualSyncService;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.player.domain.MatchSide;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

/**
 * 관리자가 경기를 등록하고 정산 상태를 관리하는 API({@code /api/admin/fixtures}).
 * <p>
 * 등록·정산 로직은 서비스로 위임하고, 목록은 {@code FixtureRepository}에서 조회한다.
 */
@RestController
@RequestMapping("/api/admin/fixtures")
@RequiredArgsConstructor
@Tag(name = "관리자 - 경기", description = "경기 등록과 배당 정산 보류 관리")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminFixtureController {

    private final ManualSyncService manualSyncService;
    private final APIbasedSyncService apiBasedSyncService;
    private final FixtureSettlementService fixtureSettlementService;
    private final FixtureRosterService fixtureRosterService;
    private final FixtureRepository fixtureRepository;
    private final com.dfkef.footballstock.economy.service.DividendService dividendService;

    /** 현재 저장된 스탯 기준 주당 배당을 지급 없이 미리 조회한다. */
    @GetMapping("/{fixtureId}/dividend-preview")
    @Operation(summary = "경기 배당 미리보기")
    public List<AdminFixtureResponse.DividendPreviewPlayer> getDividendPreview(@PathVariable long fixtureId) {
        return dividendService.getFixtureDividendPreview(fixtureId);
    }

    /** 모든 경기를 정산 보류·진행·종료 순으로, 같은 상태 안에서는 최근 킥오프부터 조회한다. */
    @GetMapping
    @Operation(summary = "관리자 경기 목록 조회")
    public List<AdminFixtureResponse.FixtureRow> getFixtures() {
        // DB가 상태 우선순위·킥오프·ID 순서를 정한 뒤, 조회한 경기의 표시 필드만 응답으로 옮긴다.
        return fixtureRepository.findAllByStatusPriority().stream()
                .map(fixture -> new AdminFixtureResponse.FixtureRow(
                        fixture.getId(),
                        fixture.getProvider(),
                        fixture.getExternalFixtureId(),
                        fixture.getCompetition(),
                        fixture.getHomeTeam(),
                        fixture.getAwayTeam(),
                        fixture.getKickoffAt(),
                        fixture.getStatus(),
                        fixture.getHomeWinOddsMilli(),
                        fixture.getDrawOddsMilli(),
                        fixture.getAwayWinOddsMilli()))
                .toList();
    }

    /** 경기의 배당 대상 명단을 선수 ID 순서로 반환한다. */
    @GetMapping("/{fixtureId}/roster")
    @Operation(summary = "경기 배당 대상 명단 조회")
    public List<AdminFixtureResponse.RosterPlayer> getRoster(@PathVariable long fixtureId) {
        return fixtureRosterService.findRosterDetails(fixtureId);
    }

    /** 보류 중인 경기의 배당을 취소한다. */
    @PostMapping("/{fixtureId}/settlement-cancel")
    @Operation(summary = "배당 정산 취소")
    public void cancelSettlement(@PathVariable long fixtureId) {
        fixtureSettlementService.cancelSettlement(fixtureId);
    }

    /**
     * 수기 운영할 경기를 등록한다 — {@code ManualSyncService}의 REST 입구.
     * <p>
     * {@link ManualSyncService#registerFixture(FixtureDraft, OddsQuote)}로 위임하고 생성된 fixture ID를 반환한다.
     * 경기 정보와 킥오프 전 odds를 한 요청으로 받아 같은 트랜잭션에서 동결한다 (§5.5).
     * 같은 정본 번호 재등록은 UNIQUE 위반으로 실패한다 — 조용히 덮어쓰지 않는다 (§5).
     *
     * @param request 등록할 경기 정보 (정본 번호·대회·팀·킥오프)와 1X2 odds
     * @return 생성된 fixture ID
     */
    @PostMapping("/register/manual")
    @Operation(summary = "수기 경기 등록", description = "관리자가 직접 운영할 경기를 배당률과 함께 등록합니다.")
    public long registerManualFixture(@RequestBody ManualFixtureRegisterRequest request) {
        return manualSyncService.registerFixture(request.draft(), request.odds());
    }

    /**
     * 자동 수집에서 빠진 API-Football 경기와 초기 배당 대상 명단을 등록한다.
     * <p>
     * 관리자는 경기 번호와 선수별 홈·원정만 지정한다. 대진·대회·팀 번호·킥오프는
     * API-Football에서 조회하며, 새 경기와 명단은 같은 트랜잭션에서 저장한다.
     *
     * @param request API-Football 경기 번호와 초기 배당 대상 명단
     * @return 새로 등록했거나 기존에 존재하던 fixture ID
     */
    @PostMapping("/register/api")
    @Operation(summary = "API-Football 경기 등록", description = "경기 번호로 공식 정보를 조회하고 초기 배당 대상 명단과 함께 등록합니다.")
    public long registerApiFootballFixture(
            @RequestBody ApiFootballFixtureRegisterRequest request
    ) {
        return apiBasedSyncService.registerFixture(request);
    }

    /**
     * 피드 검토가 필요한 종료 경기의 배당 정산을 보류한다.
     * <p>
     * 위임: {@code FixtureSettlementService.holdSettlement} → {@code Fixture.holdSettlement}({@code FINISHED}에서만 가능).
     *
     * @param fixtureId 정산을 보류할 경기 ID
     */
    @PostMapping("/{fixtureId}/settlement-hold")
    @Operation(summary = "배당 정산 보류", description = "종료 경기의 피드 검토가 끝날 때까지 배당 정산을 보류합니다.")
    public void holdSettlement(@PathVariable long fixtureId) {
        fixtureSettlementService.holdSettlement(fixtureId);
    }

    /**
     * 피드 검토가 끝난 경기의 배당 정산 보류를 해제한다.
     * <p>
     * 위임: {@code FixtureSettlementService.releaseSettlementHold} → {@code Fixture.releaseSettlementHold}({@code SETTLEMENT_HELD}에서만 가능).
     *
     * @param fixtureId 정산 보류를 해제할 경기 ID
     */
    @DeleteMapping("/{fixtureId}/settlement-hold")
    @Operation(summary = "배당 정산 보류 해제", description = "검토가 끝난 경기를 다시 정산 대상으로 돌립니다.")
    public void releaseSettlementHold(@PathVariable long fixtureId) {
        fixtureSettlementService.releaseSettlementHold(fixtureId);
    }

    /**
     * 종료 처리에서 빠진 선수 한 명을 기존 경기 명단과 배당 처리에 보완한다.
     * <p>
     * 경기 전체를 다시 종료 처리하지 않는다. 이미 지급된 선수는 기존 결과를 유지하고,
     * 아직 지급되지 않은 선수만 기존 스탯과 경기 종료 시점의 지급 대상 수량을 사용한다.
     * <p>
     * 위임: {@code FixtureSettlementService.supplementPlayer}.
     *
     * @param fixtureId 보완할 내부 경기 ID
     * @param playerId 보완할 내부 선수 ID
     * @param teamSide 해당 경기에서 선수의 홈·원정 구분
     */
    @PostMapping("/{fixtureId}/players/{playerId}/supplement")
    @Operation(summary = "누락 선수 보완", description = "종료 경기에서 빠진 선수 한 명의 명단과 배당 처리를 보완합니다.")
    public void supplementPlayer(
            @PathVariable long fixtureId,
            @PathVariable long playerId,
            @RequestParam MatchSide teamSide
    ) {
        fixtureSettlementService.supplementPlayer(fixtureId, playerId, teamSide);
    }
}
