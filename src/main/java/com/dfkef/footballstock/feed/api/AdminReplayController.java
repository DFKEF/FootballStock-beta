package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.provider.ReplayProvider;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.feed.service.ReplayBasedSyncService;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 리플레이 시작·정지 API — 관리자가 개발·데모용으로 조작한다 (§9.1). */
@RestController
@RequiredArgsConstructor
@Tag(name = "관리자 - 리플레이", description = "개발·데모용 경기 리플레이 준비와 재생 제어")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminReplayController {

    private final ReplayProvider replayProvider;
    private final ReplayBasedSyncService replayBasedSyncService;

    /**
     * classpath의 리플레이 경기 파일을 읽어 재생할 경기를 등록한다.
     *
     * @param fixtureFileName {@code replay/} 아래의 경기 JSON 파일명
     * @return 생성된 경기 ID
     */
    @PostMapping("/api/admin/replay/prepare")
    @Operation(summary = "리플레이 준비", description = "classpath replay 경로의 JSON 파일을 읽어 재생할 경기를 등록합니다.")
    public long prepare(@RequestParam String fixtureFileName) {
        return replayBasedSyncService.prepareFromFixtureFile(fixtureFileName);
    }

    /**
     * 준비한 경기를 지정한 배속으로 재생한다.
     *
     * @param fixtureId 재생할 경기 ID
     * @param speed 실제 시간 대비 재생 배속. 생략하면 30배속
     */
    @PostMapping("/api/admin/replay/{fixtureId}/start")
    @Operation(summary = "리플레이 시작", description = "준비한 경기를 지정한 배속으로 재생합니다. 기본값은 30배속입니다.")
    public void start(@PathVariable long fixtureId, @RequestParam(defaultValue = "30") int speed) {
        replayProvider.start(fixtureId, speed);
    }

    /**
     * 진행 중인 리플레이를 정지한다.
     *
     * @param fixtureId 정지할 경기 ID
     */
    @PostMapping("/api/admin/replay/{fixtureId}/stop")
    @Operation(summary = "리플레이 정지", description = "진행 중인 경기 리플레이를 정지합니다.")
    public void stop(@PathVariable long fixtureId) {
        replayProvider.stop(fixtureId);
    }
}
