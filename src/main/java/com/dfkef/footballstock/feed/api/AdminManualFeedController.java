package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.dto.RosterEntry;
import com.dfkef.footballstock.feed.provider.ManualMatchStatProvider;
import com.dfkef.footballstock.feed.provider.ManualProvider;
import com.dfkef.footballstock.feed.provider.dto.ManualStatSnapshot;
import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.feed.provider.dto.OddsQuote;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.feed.provider.ManualFixtureOddsProvider;
import com.dfkef.footballstock.feed.service.FixtureSaveService;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자가 자동 수집 대신 직접 경기 피드를 입력하는 API({@code /api/admin/manual}).
 * <p>
 * 수기 경기는 등록({@code AdminFixtureController}) 뒤 이 컨트롤러로 명단·이벤트·뉴스·odds·스탯·FT를 넣는다.
 * 배당 지급은 FT 뒤 정정 유예가 지나면 {@code FixtureSettlementScheduler}가 저장된 스탯으로 처리한다.
 */
@RestController
@RequestMapping("/api/admin/manual")
@RequiredArgsConstructor
@Tag(name = "관리자 - 수기 피드", description = "경기 이벤트·선수 뉴스·배당률·스탯·명단 수기 입력")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminManualFeedController {

    private final ManualProvider manualProvider;
    private final FixtureSaveService fixtureSaveService;
    private final ManualFixtureOddsProvider manualFixtureOddsProvider;
    private final ManualMatchStatProvider manualMatchStatProvider;
    private final FixtureRosterService fixtureRosterService;
    private final EventIngestService eventIngestService;

    /**
     * 경기 이벤트를 수기로 입력한다.
     * <p>
     * {@link ManualProvider}가 {@code provider = MANUAL}과 경로의 {@code fixtureId}를
     * 강제한 뒤 공통 이벤트 저장 경로로 전달한다.
     *
     * @param fixtureId 대상 경기 ID
     * @param event     입력할 이벤트
     */
    @PostMapping("/fixtures/{fixtureId}/events")
    @Operation(summary = "경기 이벤트 입력", description = "득점·도움·카드 등 경기 이벤트를 수기로 저장합니다.")
    public void submitFixtureEvent(
            @PathVariable long fixtureId,
            @RequestBody NormalizedEvent event
    ) {
        manualProvider.submitEvent(fixtureId, event);
    }

    /**
     * 경기와 무관한 선수 상태 이벤트를 수기로 입력한다.
     *
     * @param externalPlayerId 대상 선수의 provider 번호
     * @param event            부상·출장 정지·복귀 등 선수 이벤트
     */
    @PostMapping("/players/{externalPlayerId}/news")
    @Operation(summary = "선수 상태 이벤트 입력", description = "부상·출장 정지·복귀처럼 경기와 무관한 선수 뉴스를 입력합니다.")
    public void submitPlayerNews(
            @PathVariable long externalPlayerId,
            @RequestBody NormalizedEvent event
    ) {
        manualProvider.submitNews(externalPlayerId, event);
    }

    /**
     * API가 확보하지 못한 1X2 odds를 관리자가 수기로 스냅샷한다 (D36).
     * <p>
     * odds 3종을 받아 홈·원정 {@code w}와 함께 fixture에 스냅샷한다.
     * 킥오프 이후에도 입력할 수 있으며, {@code VOID}가 된 경기라면
     * 같은 트랜잭션에서 {@code SCHEDULED}로 복구해 기존 폴링이 다시 처리하게 한다.
     * 이미 저장된 odds는 덮어쓰지 않는다.
     * <p>
     * 위임: {@code FixtureSaveService.snapshotOddsAndRestoreVoid}(출처 키 {@code MANUAL}).
     *
     * @param fixtureId 대상 경기 ID
     * @param odds      홈 승·무승부·원정 승 odds
     */
    @PostMapping("/fixtures/{fixtureId}/odds")
    @Operation(summary = "경기 배당률 입력", description = "수기 odds를 저장하고 VOID 경기의 기존 폴링을 재개합니다.")
    public void snapshotOdds(@PathVariable long fixtureId, @RequestBody OddsQuote odds) {
        fixtureSaveService.snapshotOddsAndRestoreVoid(
                fixtureId, odds, manualFixtureOddsProvider.providerKey());
    }

    /**
     * 경기 선수 전원의 스탯을 수기로 입력한다.
     * <p>
     * 위임: {@code ManualMatchStatProvider.submitStats} — 배당 입력 저장과 봇 평점 공급을 함께 한다.
     *
     * @param fixtureId 대상 경기 ID
     * @param snapshot  수기 평점 스냅샷 ID와 결장자를 포함한 선수별 스탯
     */
    @PostMapping("/fixtures/{fixtureId}/stats")
    @Operation(summary = "경기 선수 스탯 입력", description = "경기 선수 전원의 수기 스탯과 평점 스냅샷을 입력합니다.")
    public void submitFixtureStats(
            @PathVariable long fixtureId,
            @RequestBody ManualStatSnapshot snapshot
    ) {
        manualMatchStatProvider.submitStats(fixtureId, snapshot);
    }

    /**
     * 경기의 배당 대상 상장 선수 명단을 수기로 등록한다.
     * <p>
     * 위임: {@code FixtureRosterService.registerManual} — 기존 명단을 통째로 교체하고 {@code manualRosterConfirmed}를 켠다.
     * 종료·정산 쪽 상태인 경기는 거절한다.
     *
     * @param fixtureId 대상 경기 ID
     * @param entryList 선수 외부 번호와 홈·원정 선택. 팀 번호는 Fixture에서 결정한다
     */
    @PostMapping("/fixtures/{fixtureId}/roster")
    @Operation(summary = "배당 대상 명단 등록", description = "경기 배당을 받을 상장 선수 명단과 홈·원정 정보를 등록합니다.")
    public void registerFixtureRoster(
            @PathVariable long fixtureId,
            @RequestBody List<RosterEntry> entryList
    ) {
        fixtureRosterService.registerManual(fixtureId, entryList);
    }

    /**
     * 경기 종료(FT)를 수기로 선언한다.
     * <p>
     * {@link EventIngestService#onFullTime}으로 위임한다.
     * 배당락 기준 시각이 이 호출의 커밋 시각이 된다.
     * <p>
     * 이어서 {@code ManualMatchStatProvider.markFixtureClosing}으로 봇 평점 메모리를 5분 뒤 정리하도록 표시한다.
     *
     * @param fixtureId 종료를 선언할 경기 ID
     */
    @PostMapping("/fixtures/{fixtureId}/full-time")
    @Operation(summary = "경기 종료 선언", description = "경기를 FT로 전환하고 최종 스탯 정리와 정산 대기 흐름을 시작합니다.")
    public void finishFixture(@PathVariable long fixtureId) {
        eventIngestService.onFullTime(fixtureId);
        manualMatchStatProvider.markFixtureClosing(fixtureId);
    }
}
