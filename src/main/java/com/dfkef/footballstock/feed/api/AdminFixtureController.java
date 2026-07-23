package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.service.EventIngestService;
import com.dfkef.footballstock.feed.service.FixtureSyncService.FixtureDraft;
import com.dfkef.footballstock.feed.service.ManualSyncService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** ManualProvider의 REST 입구 — 경기 등록과 골·카드·평점·뉴스 수기 입력. */
@RestController
@RequiredArgsConstructor
public class AdminFixtureController {

    private final EventIngestService eventIngestService;
    // 인터페이스가 아니라 구현체를 주입한다 — FixtureSyncService 빈이 3개라
    // (Manual/Replay/API) 타입만으로는 모호하고, 이 컨트롤러의 입구는 수기 경로뿐이다.
    private final ManualSyncService manualSyncService;

    /**
     * 경기를 수기로 등록한다 — {@code ManualSyncService}의 REST 입구.
     * <p>
     * TODO Week 3: {@link ManualSyncService#registerFixture}로 위임하고
     * 생성된 fixture ID를 반환. 같은 정본 번호 재등록은 UNIQUE 위반으로
     * 실패한다 — 조용히 덮어쓰지 않는다 (§5).
     *
     * @param draft 등록할 경기 정보 (정본 번호·대회·팀·킥오프)
     * @return 생성된 fixture ID
     */
    @PostMapping("/api/admin/fixtures")
    public long registerFixture(@RequestBody FixtureDraft draft) {
        throw new UnsupportedOperationException("TODO Week 3");
    }

    /**
     * 이벤트를 수기로 입력한다.
     * <p>
     * TODO Week 3: {@code provider = MANUAL}로 강제하고 {@code fixtureId = id}를
     * 주입한 사본으로 {@link EventIngestService#ingest} 호출.
     *
     * @param id    대상 경기 ID
     * @param event 입력할 이벤트
     */
    @PostMapping("/api/admin/fixtures/{id}/events")
    public void postEvent(@PathVariable long id, @RequestBody NormalizedEvent event) {
        throw new UnsupportedOperationException("TODO Week 3");
    }

    /**
     * 킥오프 전 1X2 odds를 스냅샷한다 (D36 — Manual odds 입력 경로).
     * <p>
     * TODO Week 3: odds 3종을 받아 {@code FixtureWeightCalculator}로 홈·원정 {@code w}를
     * 계산해 fixture에 스냅샷. 킥오프 이후 요청은 거절할 것 (소급 조작 차단 — 시간 판정은
     * 주입된 Clock으로).
     *
     * @param id 대상 경기 ID
     */
    @PostMapping("/api/admin/fixtures/{id}/odds")
    public void snapshotOdds(@PathVariable long id /* TODO odds 3종 요청 DTO */) {
        throw new UnsupportedOperationException("TODO Week 3");
    }

    /**
     * 경기 종료(FT)를 수기로 선언한다 — Manual 경로의 FT 신호.
     * <p>
     * TODO Week 3: {@link EventIngestService#onFullTime}으로 위임.
     * 배당락 기준 시각이 이 호출의 커밋 시각이 된다 (onFullTime javadoc 참조).
     *
     * @param id 종료를 선언할 경기 ID
     */
    @PostMapping("/api/admin/fixtures/{id}/full-time")
    public void declareFullTime(@PathVariable long id) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
