package com.dfkef.footballstock.feed.provider.dto;

import java.util.List;

/**
 * 리플레이 시간축에서 특정 분에 노출할 평점 스냅샷.
 *
 * @param ratingSnapshotId 같은 스냅샷을 재생해도 변하지 않는 자연키
 * @param minute 재생 시작 뒤 이 스냅샷을 공급할 경기 분
 * @param statLineList 해당 시점의 선수별 스탯
 */
public record ReplayRatingSnapshot(String ratingSnapshotId, int minute, List<StatLine> statLineList) {
}
