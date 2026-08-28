package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.WatchlistFolderResponse;
import com.dfkef.footballstock.market.service.WatchlistService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 내 관심 종목 폴더와 폴더 안 종목 관리 API. */
@RestController
@RequestMapping("/api/watchlist-folders")
@RequiredArgsConstructor
public class WatchlistController {

    private final WatchlistService watchlistService;

    /** @return 사용자 지정 순서로 정렬된 내 관심 폴더 목록 */
    @GetMapping
    public List<WatchlistFolderResponse> getMyFolders() {
        return watchlistService.getFolders(currentMemberId());
    }

    /**
     * 내 관심 폴더에 선수를 추가한다.
     *
     * @param folderId 대상 폴더 ID
     * @param playerId 추가할 선수 ID
     */
    @PostMapping("/{folderId}/players/{playerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void addPlayer(
            @PathVariable long folderId,
            @PathVariable long playerId
    ) {
        watchlistService.addPlayer(currentMemberId(), folderId, playerId);
    }

    /**
     * 내 관심 폴더에서 선수를 제거한다.
     *
     * @param folderId 대상 폴더 ID
     * @param playerId 제거할 선수 ID
     */
    @DeleteMapping("/{folderId}/players/{playerId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removePlayer(
            @PathVariable long folderId,
            @PathVariable long playerId
    ) {
        watchlistService.removePlayer(currentMemberId(), folderId, playerId);
    }

    /**
     * 현재 요청의 인증된 회원 ID를 꺼낸다.
     * <p>
     * TODO 7단계: {@code SecurityContext}에서 꺼내기.
     *
     * @return 인증된 회원 ID
     */
    private long currentMemberId() {
        throw new UnsupportedOperationException("TODO 7단계");
    }
}
