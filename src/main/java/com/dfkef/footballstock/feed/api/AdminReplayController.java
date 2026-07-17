package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.provider.ReplayProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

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
