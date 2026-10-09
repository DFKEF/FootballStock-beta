package com.dfkef.footballstock.feed.api;

import com.dfkef.footballstock.feed.dto.AdminReplayRequest;
import com.dfkef.footballstock.feed.dto.AdminReplayResponse;
import com.dfkef.footballstock.feed.provider.ReplayProvider;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.feed.service.ReplayBasedSyncService;
import com.dfkef.footballstock.feed.service.ReplayFixtureFileService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 리플레이 시작·정지 API — 관리자가 개발·데모용으로 조작한다 (§9.1).
 * <p>
 * <b>사용 순서</b> — 파일 업로드({@code /files}) → 준비({@code /prepare}, 경기·odds·명단 등록)
 * → 시작({@code /{fixtureId}/start}) → 필요하면 정지({@code /{fixtureId}/stop}).
 * 재생이 이벤트·평점을 모두 내보내면 {@code ReplayProvider.tick}이 최종 스탯 저장과 FT 처리까지 한다.
 */
@RestController
@RequiredArgsConstructor
@Tag(name = "관리자 - 리플레이", description = "개발·데모용 경기 리플레이 준비와 재생 제어")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminReplayController {

    private final ReplayProvider replayProvider;
    private final ReplayBasedSyncService replayBasedSyncService;
    private final ReplayFixtureFileService replayFixtureFileService;

    /** 업로드해 보관 중인 리플레이 경기 파일을 조회한다. */
    @GetMapping("/api/admin/replay/files")
    @Operation(summary = "리플레이 파일 목록", description = "업로드해 보관 중인 리플레이 경기 파일을 최근 업로드 순서로 조회합니다.")
    public List<AdminReplayResponse.File> getFiles() {
        return replayFixtureFileService.getFiles();
    }

    /**
     * 리플레이 경기 JSON을 올려 서버에 보관한다.
     * <p>
     * 경기 준비와 재생 시작이 서로 다른 요청에서 같은 파일을 다시 읽으므로, 업로드한 내용을 먼저 보관해 둔다.
     *
     * @param fixtureFile 리플레이 경기 JSON 파일
     * @param odds 파일에 odds가 없을 때 사용할 수기 홈 승·무승부·원정 승 배당률
     * @return 리플레이 준비에 넘길 보관 파일 이름 ({@code {externalFixtureId}.json})
     */
    @PostMapping(value = "/api/admin/replay/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "리플레이 파일 업로드", description = "파일에 odds가 없으면 같은 요청의 수기 1X2 odds를 함께 보관합니다.")
    public String uploadFixtureFile(
            @RequestPart("fixtureFile") MultipartFile fixtureFile,
            @Valid @RequestPart(value = "odds", required = false) AdminReplayRequest.Odds odds
    ) {
        return replayFixtureFileService.upload(
                fixtureFile,
                odds == null ? null : odds.toOddsQuote()
        );
    }

    /**
     * 업로드로 보관한 리플레이 경기 파일을 읽어 재생할 경기를 등록한다.
     *
     * @param fixtureFileName 업로드가 돌려준 보관 파일 이름
     * @return 생성된 경기 ID
     */
    @PostMapping("/api/admin/replay/prepare")
    @Operation(summary = "리플레이 준비", description = "업로드로 보관한 JSON 파일을 읽어 재생할 경기를 등록합니다.")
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

    /** 경기 하나의 현재 리플레이 재생 상태를 조회한다. */
    @GetMapping("/api/admin/replay/{fixtureId}/status")
    @Operation(summary = "리플레이 재생 상태", description = "재생 여부와 배속, 경과 경기 분, 처리한 이벤트 수를 조회합니다.")
    public AdminReplayResponse.Status getStatus(@PathVariable long fixtureId) {
        return replayProvider.getStatus(fixtureId);
    }
}
