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
import com.dfkef.footballstock.player.domain.Player;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원이 소유한 관심 폴더와 그 안의 종목을 관리한다.
 * <p>
 * <b>호출하는 곳</b> — {@code WatchlistController}. 모든 수정은 {@code requireOwnedFolder}로 본인 폴더인지 먼저 확인한다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class WatchlistService {

    private final WatchlistFolderRepository watchlistFolderRepository;
    private final WatchlistFolderItemRepository watchlistFolderItemRepository;
    private final PlayerRepository playerRepository;
    private final Clock clock;

    /** 회원이 소유한 폴더를 사용자 지정 순서로 반환한다. 호출: {@code WatchlistController.getMyFolders}. */
    public List<WatchlistFolderResponse> getFolders(long memberId) {
        List<WatchlistFolder> folderList =
                watchlistFolderRepository.findByMember_IdOrderBySortOrderAscIdAsc(memberId);
        if (folderList.isEmpty()) {
            return List.of();
        }

        // 폴더 항목과 선수 정보를 일괄 조회해 폴더 수만큼 쿼리가 늘어나는 일을 막는다.
        List<Long> folderIdList = folderList.stream().map(WatchlistFolder::getId).toList();
        List<WatchlistFolderItem> itemList = watchlistFolderItemRepository
                .findByFolderIdInOrderByCreatedAtAscPlayerIdAsc(folderIdList);
        List<Long> playerIdList = itemList.stream()
                .map(WatchlistFolderItem::getPlayerId)
                .distinct()
                .toList();
        Map<Long, Player> playerMap = playerRepository.findAllById(playerIdList).stream()
                .collect(Collectors.toMap(Player::getId, Function.identity()));
        Map<Long, List<WatchlistFolderResponse.Player>> playerResponseMap = new HashMap<>();
        for (WatchlistFolderItem item : itemList) {
            Player player = playerMap.get(item.getPlayerId());
            // 폴더 항목의 선수 행을 찾지 못하면 응답에서만 뺀다.
            if (player == null) {
                continue;
            }
            playerResponseMap.computeIfAbsent(item.getFolderId(), ignored -> new ArrayList<>())
                    .add(toPlayerResponse(player));
        }

        return folderList.stream()
                .map(folder -> toResponse(
                        folder,
                        playerResponseMap.getOrDefault(folder.getId(), List.of())))
                .toList();
    }

    /**
     * 새 폴더를 회원의 마지막 표시 순서에 추가한다.
     * <p>
     * <b>호출하는 곳</b> — {@code WatchlistController.createFolder}.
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
        log.info("Watchlist folder created. memberId={}, folderId={}", memberId, folder.getId());
        return toResponse(folder, List.of());
    }

    /**
     * 회원이 소유한 폴더의 이름을 변경한다.
     * <p>
     * 현재 운영 코드에서 부르는 곳은 없다(테스트만). API는 {@link #updateFolder}를 쓴다.
     *
     * @param memberId 요청 회원 ID
     * @param folderId 변경할 폴더 ID
     * @param name 새 폴더 이름
     */
    @Transactional
    public void renameFolder(long memberId, long folderId, String name) {
        WatchlistFolder folder = requireOwnedFolder(memberId, folderId);
        folder.rename(name);
        log.info("Watchlist folder renamed. memberId={}, folderId={}", memberId, folderId);
    }

    /**
     * 회원이 소유한 폴더의 표시 순서를 변경한다.
     * <p>
     * 현재 운영 코드에서 부르는 곳은 없다(테스트만). API는 {@link #updateFolder}를 쓴다.
     *
     * @param memberId 요청 회원 ID
     * @param folderId 변경할 폴더 ID
     * @param sortOrder 새 표시 순서
     */
    @Transactional
    public void changeFolderSortOrder(long memberId, long folderId, int sortOrder) {
        WatchlistFolder folder = requireOwnedFolder(memberId, folderId);
        folder.changeSortOrder(sortOrder);
        log.info("Watchlist folder order changed. memberId={}, folderId={}, sortOrder={}",
                memberId, folderId, sortOrder);
    }

    /**
     * 한 PATCH 요청에 들어온 이름과 표시 순서를 같은 트랜잭션에서 변경한다.
     * <p>
     * <b>호출하는 곳</b> — {@code WatchlistController.updateFolder}({@code PATCH /api/watchlist-folders/{folderId}}).
     *
     * @param memberId 요청 회원 ID
     * @param folderId 변경할 폴더 ID
     * @param name 새 이름. 변경하지 않으면 null
     * @param sortOrder 새 표시 순서. 변경하지 않으면 null
     */
    @Transactional
    public void updateFolder(
            long memberId,
            long folderId,
            String name,
            Integer sortOrder
    ) {
        WatchlistFolder folder = requireOwnedFolder(memberId, folderId);
        if (name != null) {
            folder.rename(name);
        }
        if (sortOrder != null) {
            folder.changeSortOrder(sortOrder);
        }
        log.info("Watchlist folder updated. memberId={}, folderId={}", memberId, folderId);
    }

    /**
     * 회원이 소유한 폴더와 그 안의 관심 종목을 삭제한다.
     * <p>
     * <b>호출하는 곳</b> — {@code WatchlistController.deleteFolder}.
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
        log.info("Watchlist folder deleted. memberId={}, folderId={}", memberId, folderId);
    }

    /** 소유한 폴더에 종목을 추가한다. 이미 들어 있으면 그대로 둔다. 호출: {@code WatchlistController.addPlayer}. */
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
        log.info("Player added to watchlist. memberId={}, folderId={}, playerId={}",
                memberId, folderId, playerId);
    }

    /** 소유한 폴더에서 지정한 종목만 제거한다. 호출: {@code WatchlistController.removePlayer}. */
    @Transactional
    public void removePlayer(long memberId, long folderId, long playerId) {
        requireOwnedFolder(memberId, folderId);
        watchlistFolderItemRepository.deleteById(
                new WatchlistFolderItemId(folderId, playerId));
        log.info("Player removed from watchlist. memberId={}, folderId={}, playerId={}",
                memberId, folderId, playerId);
    }

    /** 회원 본인의 폴더만 돌려준다. 없거나 다른 회원의 폴더면 {@code WATCHLIST_FOLDER_NOT_FOUND}로 거절한다. */
    private WatchlistFolder requireOwnedFolder(long memberId, long folderId) {
        return watchlistFolderRepository.findByIdAndMember_Id(folderId, memberId)
                .orElseThrow(
                        () -> new BusinessException(ErrorCode.WATCHLIST_FOLDER_NOT_FOUND));
    }

    private WatchlistFolderResponse toResponse(
            WatchlistFolder folder,
            List<WatchlistFolderResponse.Player> playerList
    ) {
        return new WatchlistFolderResponse(
                folder.getId(),
                folder.getName(),
                folder.getSortOrder(),
                List.copyOf(playerList));
    }

    private WatchlistFolderResponse.Player toPlayerResponse(Player player) {
        return new WatchlistFolderResponse.Player(
                player.getId(),
                player.getName(),
                player.getPhotoUrl(),
                player.getTeam(),
                player.getPosition());
    }
}
