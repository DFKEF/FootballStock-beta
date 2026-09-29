package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.WatchlistFolderResponse;
import com.dfkef.footballstock.market.dto.WatchlistFolderRequest;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.market.service.WatchlistService;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;

/** 내 관심 종목 폴더와 폴더 안 종목 관리 API. 모든 요청은 {@code WatchlistService}로 위임한다. */
@RestController
@RequestMapping("/api/watchlist-folders")
@RequiredArgsConstructor
@Tag(name = "관심 종목", description = "내 관심 폴더 조회와 폴더별 선수 관리")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class WatchlistController {

    private final WatchlistService watchlistService;

    /** 사용자 지정 순서로 정렬된 내 관심 폴더 목록을 반환한다. */
    @GetMapping
    @Operation(summary = "내 관심 폴더 조회", description = "사용자 지정 순서의 폴더와 폴더별 관심 선수를 반환합니다.")
    public List<WatchlistFolderResponse> getMyFolders(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        return watchlistService.getFolders(memberId);
    }

    /** 새 관심 폴더를 마지막 표시 순서에 만든다. */
    @PostMapping
    @Operation(summary = "관심 폴더 생성", description = "내 마지막 폴더 뒤에 새 폴더를 만듭니다.")
    @ResponseStatus(HttpStatus.CREATED)
    public WatchlistFolderResponse createFolder(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @Valid @RequestBody WatchlistFolderRequest.Create request
    ) {
        return watchlistService.createFolder(memberId, request.name());
    }

    /** 요청 본문에 들어온 이름과 표시 순서만 변경한다. */
    @PatchMapping("/{folderId}")
    @Operation(summary = "관심 폴더 수정", description = "이름과 표시 순서 중 전달된 값만 변경합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateFolder(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long folderId,
            @Valid @RequestBody WatchlistFolderRequest.Update request
    ) {
        watchlistService.updateFolder(memberId, folderId, request.name(), request.sortOrder());
    }

    /** 내 관심 폴더와 그 안의 항목을 함께 삭제한다. */
    @DeleteMapping("/{folderId}")
    @Operation(summary = "관심 폴더 삭제", description = "내 폴더와 폴더 안 관심 선수를 함께 삭제합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteFolder(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long folderId
    ) {
        watchlistService.deleteFolder(memberId, folderId);
    }

    /**
     * 내 관심 폴더에 선수를 추가한다.
     *
     * @param folderId 대상 폴더 ID
     * @param playerId 추가할 선수 ID
     */
    @PostMapping("/{folderId}/players/{playerId}")
    @Operation(summary = "관심 선수 추가", description = "내 관심 폴더에 선수를 추가합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addPlayer(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long folderId,
            @PathVariable long playerId
    ) {
        watchlistService.addPlayer(memberId, folderId, playerId);
    }

    /**
     * 내 관심 폴더에서 선수를 제거한다.
     *
     * @param folderId 대상 폴더 ID
     * @param playerId 제거할 선수 ID
     */
    @DeleteMapping("/{folderId}/players/{playerId}")
    @Operation(summary = "관심 선수 제거", description = "내 관심 폴더에서 선수를 제거합니다.")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removePlayer(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long folderId,
            @PathVariable long playerId
    ) {
        watchlistService.removePlayer(memberId, folderId, playerId);
    }
}
