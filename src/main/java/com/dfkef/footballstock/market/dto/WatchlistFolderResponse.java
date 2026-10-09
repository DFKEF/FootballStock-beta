package com.dfkef.footballstock.market.dto;

import java.util.List;

/**
 * 관심 폴더 조회 응답.
 * <p>
 * <b>만드는 곳</b> — {@code WatchlistService}(폴더 조회·생성). 담긴 선수는 폴더에 추가한 순서다.
 *
 * @param id 폴더 ID
 * @param name 폴더 이름
 * @param sortOrder 사용자 지정 표시 순서
 * @param players 폴더에 담긴 관심 선수
 */
public record WatchlistFolderResponse(
        long id,
        String name,
        int sortOrder,
        List<Player> players
) {

    /**
     * 폴더 안에서 화면에 표시할 선수 기본 정보.
     *
     * @param playerId 선수 ID
     * @param name 선수 이름
     * @param photoUrl 선수 사진 주소
     * @param team 소속 팀
     * @param position 포지션
     */
    public record Player(
            long playerId,
            String name,
            String photoUrl,
            String team,
            String position
    ) {
    }
}
