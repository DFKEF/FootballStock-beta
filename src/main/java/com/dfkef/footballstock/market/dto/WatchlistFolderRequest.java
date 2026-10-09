package com.dfkef.footballstock.market.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/**
 * 관심 폴더 생성·수정 요청 record 묶음. 인스턴스를 만들지 않는 이름공간 클래스다.
 * <p>
 * <b>쓰는 곳</b> — {@code WatchlistController}({@code POST /api/watchlist-folders}는 {@code Create}, {@code PATCH /api/watchlist-folders/{folderId}}는 {@code Update}).
 */
public final class WatchlistFolderRequest {

    private WatchlistFolderRequest() {
    }

    /**
     * 새 폴더 이름을 받는다.
     *
     * @param name 공백이 아니며 50자 이하인 폴더 이름
     */
    public record Create(
            @NotBlank @Size(max = 50) String name
    ) {
    }

    /**
     * 전달된 값만 폴더에 반영한다.
     *
     * @param name 새 폴더 이름. 변경하지 않으면 null
     * @param sortOrder 새 표시 순서. 변경하지 않으면 null
     */
    public record Update(
            @Size(min = 1, max = 50) String name,
            @PositiveOrZero Integer sortOrder
    ) {
    }
}
