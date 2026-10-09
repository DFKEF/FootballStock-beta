package com.dfkef.footballstock.market.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 관심 폴더에 들어간 종목. 같은 종목은 서로 다른 폴더에 각각 들어갈 수 있다.
 * <p>
 * 복합키 {@code (folderId, playerId)}라 한 폴더에는 같은 종목이 한 번만 들어간다.
 * <b>만드는 곳</b> — {@code WatchlistService.addPlayer}. <b>지우는 곳</b> — {@code WatchlistService.removePlayer}·{@code deleteFolder}.
 */
@Entity
@Table(name = "watchlist_folder_item")
@IdClass(WatchlistFolderItemId.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WatchlistFolderItem {

    @Id
    @Column(name = "folder_id")
    private Long folderId;

    @Id
    @Column(name = "player_id")
    private Long playerId;

    @Column(nullable = false)
    private Instant createdAt;

    private WatchlistFolderItem(Long folderId, Long playerId, Instant createdAt) {
        this.folderId = folderId;
        this.playerId = playerId;
        this.createdAt = createdAt;
    }

    /** 관심 폴더에 종목을 추가한 시각까지 함께 고정한다. 호출: {@code WatchlistService.addPlayer}. */
    public static WatchlistFolderItem create(
            Long folderId,
            Long playerId,
            Instant createdAt
    ) {
        return new WatchlistFolderItem(folderId, playerId, createdAt);
    }
}
