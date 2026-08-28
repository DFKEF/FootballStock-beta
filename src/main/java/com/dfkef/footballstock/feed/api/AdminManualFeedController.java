package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.provider.FixtureOddsProvider.OddsQuote;
import com.dfkef.footballstock.feed.provider.ManualMatchStatProvider;
import com.dfkef.footballstock.feed.provider.ManualMatchStatProvider.ManualStatSnapshot;
import com.dfkef.footballstock.feed.provider.ManualProvider;
import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FixtureRosterService;
import com.dfkef.footballstock.feed.service.FixtureRosterService.RosterEntry;
import com.dfkef.footballstock.feed.service.ManualSyncService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관리자가 자동 수집 대신 직접 경기 피드를 입력하는 API. */
@RestController
@RequestMapping("/api/admin/manual")
@RequiredArgsConstructor
public class AdminManualFeedController {

    private final ManualProvider manualProvider;
    private final ManualSyncService manualSyncService;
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
    public void submitPlayerNews(
            @PathVariable long externalPlayerId,
            @RequestBody NormalizedEvent event
    ) {
        manualProvider.submitNews(externalPlayerId, event);
    }

    /**
     * 킥오프 전 1X2 odds를 수기로 스냅샷한다 (D36).
     * <p>
     * odds 3종을 받아 홈·원정 {@code w}와 함께 fixture에 스냅샷한다.
     *
     * @param fixtureId 대상 경기 ID
     * @param odds      홈 승·무승부·원정 승 odds
     */
    @PostMapping("/fixtures/{fixtureId}/odds")
    public void snapshotOdds(@PathVariable long fixtureId, @RequestBody OddsQuote odds) {
        manualSyncService.snapshotOdds(fixtureId, odds);
    }

    /**
     * 경기 선수 전원의 스탯을 수기로 입력한다.
     *
     * @param fixtureId 대상 경기 ID
     * @param snapshot  수기 평점 스냅샷 ID와 결장자를 포함한 선수별 스탯
     */
    @PostMapping("/fixtures/{fixtureId}/stats")
    public void submitFixtureStats(
            @PathVariable long fixtureId,
            @RequestBody ManualStatSnapshot snapshot
    ) {
        manualMatchStatProvider.submitStats(fixtureId, snapshot);
    }

    /**
     * 경기의 배당 대상 상장 선수 명단을 수기로 등록한다.
     *
     * @param fixtureId 대상 경기 ID
     * @param entryList 선수 외부 번호·팀·홈원정 정보
     */
    @PostMapping("/fixtures/{fixtureId}/roster")
    public void registerFixtureRoster(
            @PathVariable long fixtureId,
            @RequestBody List<RosterEntry> entryList
    ) {
        fixtureRosterService.register(fixtureId, entryList);
    }

    /**
     * 경기 종료(FT)를 수기로 선언한다.
     * <p>
     * {@link EventIngestService#onFullTime}으로 위임한다.
     * 배당락 기준 시각이 이 호출의 커밋 시각이 된다.
     *
     * @param fixtureId 종료를 선언할 경기 ID
     */
    @PostMapping("/fixtures/{fixtureId}/full-time")
    public void finishFixture(@PathVariable long fixtureId) {
        eventIngestService.onFullTime(fixtureId);
        manualMatchStatProvider.markFixtureClosing(fixtureId);
    }
}
