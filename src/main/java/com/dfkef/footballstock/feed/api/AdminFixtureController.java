package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.service.APIbasedSyncService;
import com.dfkef.footballstock.feed.service.FixtureSettlementService;
import com.dfkef.footballstock.feed.service.FixtureSyncService.FixtureDraft;
import com.dfkef.footballstock.feed.service.ManualSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관리자가 경기를 등록하고 정산 상태를 관리하는 API. */
@RestController
@RequestMapping("/api/admin/fixtures")
@RequiredArgsConstructor
public class AdminFixtureController {

    private final ManualSyncService manualSyncService;
    private final APIbasedSyncService apiBasedSyncService;
    private final FixtureSettlementService fixtureSettlementService;

    /**
     * 수기 운영할 경기를 등록한다 — {@code ManualSyncService}의 REST 입구.
     * <p>
     * {@link ManualSyncService#registerFixture}로 위임하고 생성된 fixture ID를 반환한다.
     * 같은 정본 번호 재등록은 UNIQUE 위반으로 실패한다 — 조용히 덮어쓰지 않는다 (§5).
     *
     * @param draft 등록할 경기 정보 (정본 번호·대회·팀·킥오프)
     * @return 생성된 fixture ID
     */
    @PostMapping("/manual")
    public long registerManualFixture(@RequestBody FixtureDraft draft) {
        return manualSyncService.registerFixture(draft);
    }

    /**
     * 알려진 API-Football 경기를 라이브 폴링 대상으로 등록한다.
     *
     * @param draft 등록할 경기 정보
     * @return 생성된 fixture ID
     */
    @PostMapping("/api-football")
    public long registerApiFootballFixture(@RequestBody FixtureDraft draft) {
        return apiBasedSyncService.registerFixture(draft);
    }

    /**
     * 피드 검토가 필요한 종료 경기의 배당 정산을 보류한다.
     *
     * @param fixtureId 정산을 보류할 경기 ID
     */
    @PostMapping("/{fixtureId}/settlement-hold")
    public void holdSettlement(@PathVariable long fixtureId) {
        fixtureSettlementService.holdSettlement(fixtureId);
    }

    /**
     * 피드 검토가 끝난 경기의 배당 정산 보류를 해제한다.
     *
     * @param fixtureId 정산 보류를 해제할 경기 ID
     */
    @DeleteMapping("/{fixtureId}/settlement-hold")
    public void releaseSettlementHold(@PathVariable long fixtureId) {
        fixtureSettlementService.releaseSettlementHold(fixtureId);
    }
}
