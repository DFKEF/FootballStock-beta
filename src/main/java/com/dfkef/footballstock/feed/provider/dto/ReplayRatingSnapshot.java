package com.dfkef.footballstock.feed.provider.dto;

import java.util.List;

/**
 * 리플레이 시간축에서 특정 분에 노출할 평점 스냅샷.
 * <p>
 * <b>만드는 곳</b> — {@code ReplayMatchStatProvider.readRatingSnapshotList}(JSON {@code ratingSnapshots}).
 * <b>쓰는 곳</b> — {@code ReplayProvider.tick}이 {@code minute}이 되면 이벤트보다 먼저 {@code BotContextFactory.updateRating}으로 봇에게 공급한다.
 * DB에는 저장하지 않는다.
 *
 * @param ratingSnapshotId 같은 스냅샷을 재생해도 변하지 않는 자연키
 * @param minute 재생 시작 뒤 이 스냅샷을 공급할 경기 분
 * @param statLineList 해당 시점의 선수별 스탯
 */
public record ReplayRatingSnapshot(String ratingSnapshotId, int minute, List<StatLine> statLineList) {
}
