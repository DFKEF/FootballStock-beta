package com.dfkef.footballstock.market.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** {@link WatchlistFolderItem}의 복합키 (folder_id, player_id). {@code WatchlistFolderItemRepository}의 ID 타입이자 {@code WatchlistService}의 중복 확인·삭제 키다. */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class WatchlistFolderItemId implements Serializable {

    private Long folderId;
    private Long playerId;
}