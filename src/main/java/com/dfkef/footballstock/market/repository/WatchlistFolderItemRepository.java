package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.WatchlistFolderItem;
import com.dfkef.footballstock.market.domain.WatchlistFolderItemId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 관심 폴더와 종목의 복합키 항목 저장소. */
public interface WatchlistFolderItemRepository
        extends JpaRepository<WatchlistFolderItem, WatchlistFolderItemId> {

    /** 여러 폴더의 종목을 등록 순서로 한 번에 조회한다. 호출: {@code WatchlistService.getFolders}. */
    List<WatchlistFolderItem> findByFolderIdInOrderByCreatedAtAscPlayerIdAsc(
            List<Long> folderIdList);

    /** 폴더를 삭제하기 전에 외래키로 연결된 모든 종목을 제거한다. 호출: {@code WatchlistService.deleteFolder}. */
    @Modifying
    @Query("DELETE FROM WatchlistFolderItem item WHERE item.folderId = :folderId")
    void deleteByFolderId(@Param("folderId") Long folderId);
}
