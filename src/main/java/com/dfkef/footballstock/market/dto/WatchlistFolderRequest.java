package com.dfkef.footballstock.market.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** 관심 폴더 생성·수정 요청. */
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
