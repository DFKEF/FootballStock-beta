package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.provider.ReplayProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 리플레이 시작·정지 API — 관리자가 개발·데모용으로 조작한다 (§9.1). */
@RestController
@RequiredArgsConstructor
public class AdminReplayController {

    private final ReplayProvider replayProvider;

    @PostMapping("/api/admin/replay/{fixtureId}/start")
    public void start(@PathVariable long fixtureId, @RequestParam(defaultValue = "30") int speed) {
        replayProvider.start(fixtureId, speed);
    }

    @PostMapping("/api/admin/replay/{fixtureId}/stop")
    public void stop(@PathVariable long fixtureId) {
        replayProvider.stop(fixtureId);
    }
}
