package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.service.EventIngestService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** ManualProvider의 REST 입구 (§9.1) — 골·카드·평점·뉴스를 관리자가 직접 입력. */
@RestController
@RequiredArgsConstructor
public class AdminFixtureController {

    private final EventIngestService eventIngestService;

    @PostMapping("/api/admin/fixtures/{id}/events")
    public void postEvent(@PathVariable long id, @RequestBody NormalizedEvent event) {
        // TODO Week 3: provider=MANUAL 강제, fixtureId=id 주입한 사본으로 ingest
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
