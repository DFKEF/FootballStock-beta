package com.dfkef.footballstock.market.dto;

/** 관심 폴더 조회 응답. */
public record WatchlistFolderResponse(
        long id,
        String name,
        int sortOrder
) {
}
