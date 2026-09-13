package com.dfkef.footballstock.feed.provider.dto;

import java.util.List;

/**
 * 수기 스탯 요청 한 건에 포함되는 평점 스냅샷.
 *
 * @param ratingSnapshotId 같은 입력의 중복 반영을 막는 호출자 지정 자연키
 * @param statLineList 결장자를 포함한 경기 대상 선수 전원의 스탯
 */
public record ManualStatSnapshot(String ratingSnapshotId, List<StatLine> statLineList) {
}
