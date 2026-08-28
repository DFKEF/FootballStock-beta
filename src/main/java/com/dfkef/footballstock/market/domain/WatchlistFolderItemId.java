package com.dfkef.footballstock.market.domain;

import java.io.Serializable;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/** {@link WatchlistFolderItem}의 복합키 (folder_id, player_id). */
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class WatchlistFolderItemId implements Serializable {

    private Long folderId;
    private Long playerId;
}