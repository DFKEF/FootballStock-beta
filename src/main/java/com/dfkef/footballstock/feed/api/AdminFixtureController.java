package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.service.EventIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** ManualProvider의 REST 입구 — 골·카드·평점·뉴스를 관리자가 직접 입력. */
@RestController
@RequiredArgsConstructor
public class AdminFixtureController {

    private final EventIngestService eventIngestService;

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
}
