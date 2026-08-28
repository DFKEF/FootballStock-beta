package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.global.error.BusinessException;
import com.dfkef.footballstock.global.error.ErrorCode;
import com.dfkef.footballstock.market.domain.WatchlistFolder;
import com.dfkef.footballstock.market.domain.WatchlistFolderItem;
import com.dfkef.footballstock.market.domain.WatchlistFolderItemId;
import com.dfkef.footballstock.market.dto.WatchlistFolderResponse;
import com.dfkef.footballstock.market.repository.WatchlistFolderItemRepository;
import com.dfkef.footballstock.market.repository.WatchlistFolderRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 회원이 소유한 관심 폴더와 그 안의 종목을 관리한다. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class WatchlistService {

    private final WatchlistFolderRepository watchlistFolderRepository;
    private final WatchlistFolderItemRepository watchlistFolderItemRepository;
    private final PlayerRepository playerRepository;
    private final Clock clock;

    /** 회원이 소유한 폴더를 사용자 지정 순서로 반환한다. */
    public List<WatchlistFolderResponse> getFolders(long memberId) {
        return watchlistFolderRepository.findByMember_IdOrderBySortOrderAscIdAsc(memberId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * 새 폴더를 회원의 마지막 표시 순서에 추가한다.
     *
     * @param memberId 폴더를 소유할 회원 ID
     * @param name 새 폴더 이름
     * @return 생성된 폴더
     */
    @Transactional
    public WatchlistFolderResponse createFolder(long memberId, String name) {
        // 회원가입 때 생성한 기본 폴더에서 소유 회원과 현재 마지막 순서를 가져온다.
        WatchlistFolder lastFolder =
                watchlistFolderRepository
                        .findTopByMember_IdOrderBySortOrderDescIdDesc(memberId)
                        .orElseThrow(
                                () -> new BusinessException(
                                        ErrorCode.WATCHLIST_FOLDER_NOT_FOUND));

        // 마지막 폴더 뒤에 새 폴더를 저장한다.
        WatchlistFolder folder = watchlistFolderRepository.save(
                WatchlistFolder.builder()
                        .member(lastFolder.getMember())
                        .name(name)
                        .sortOrder(lastFolder.getSortOrder() + 1)
                        .build());
        return toResponse(folder);
    }

    /**
     * 회원이 소유한 폴더의 이름을 변경한다.
     *
     * @param memberId 요청 회원 ID
     * @param folderId 변경할 폴더 ID
     * @param name 새 폴더 이름
     */
    @Transactional
    public void renameFolder(long memberId, long folderId, String name) {
        WatchlistFolder folder = requireOwnedFolder(memberId, folderId);
        folder.rename(name);
    }

    /**
     * 회원이 소유한 폴더의 표시 순서를 변경한다.
     *
     * @param memberId 요청 회원 ID
     * @param folderId 변경할 폴더 ID
     * @param sortOrder 새 표시 순서
     */
    @Transactional
    public void changeFolderSortOrder(long memberId, long folderId, int sortOrder) {
        WatchlistFolder folder = requireOwnedFolder(memberId, folderId);
        folder.changeSortOrder(sortOrder);
    }

    /**
     * 회원이 소유한 폴더와 그 안의 관심 종목을 삭제한다.
     *
     * @param memberId 요청 회원 ID
     * @param folderId 삭제할 폴더 ID
     */
    @Transactional
    public void deleteFolder(long memberId, long folderId) {
        WatchlistFolder folder = requireOwnedFolder(memberId, folderId);

        // 외래키로 연결된 관심 종목을 먼저 지운 뒤 폴더를 삭제한다.
        watchlistFolderItemRepository.deleteByFolderId(folderId);
        watchlistFolderRepository.delete(folder);
    }

    /** 소유한 폴더에 종목을 추가한다. 이미 들어 있으면 그대로 둔다. */
    @Transactional
    public void addPlayer(long memberId, long folderId, long playerId) {
        requireOwnedFolder(memberId, folderId);
        if (!playerRepository.existsById(playerId)) {
            throw new BusinessException(ErrorCode.PLAYER_NOT_FOUND);
        }

        WatchlistFolderItemId itemId = new WatchlistFolderItemId(folderId, playerId);
        if (watchlistFolderItemRepository.existsById(itemId)) {
            return;
        }

        watchlistFolderItemRepository.save(
                WatchlistFolderItem.create(folderId, playerId, clock.instant()));
    }

    /** 소유한 폴더에서 지정한 종목만 제거한다. */
    @Transactional
    public void removePlayer(long memberId, long folderId, long playerId) {
        requireOwnedFolder(memberId, folderId);
        watchlistFolderItemRepository.deleteById(
                new WatchlistFolderItemId(folderId, playerId));
    }

    private WatchlistFolder requireOwnedFolder(long memberId, long folderId) {
        return watchlistFolderRepository.findByIdAndMember_Id(folderId, memberId)
                .orElseThrow(
                        () -> new BusinessException(ErrorCode.WATCHLIST_FOLDER_NOT_FOUND));
    }

    private WatchlistFolderResponse toResponse(WatchlistFolder folder) {
        return new WatchlistFolderResponse(
                folder.getId(),
                folder.getName(),
                folder.getSortOrder());
    }
}
