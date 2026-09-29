package com.dfkef.footballstock.feed.event;

import java.time.Instant;

/**
 * 경기 저장이 끝난 뒤 30분 전 선수 소속 확인 예약을 다시 계산하라는 내부 이벤트.
 * <p>
 * 발행 시점에는 아직 경기 변경 트랜잭션 안일 수 있다. 소비자는 커밋 후 실행되며,
 * {@code fixtureId}로 DB를 다시 조회해 최신 provider·상태·킥오프를 확인한다.
 * {@code kickoffAt}은 발행 당시 저장한 시각을 함께 전달해 이벤트 자체가 어떤 변경에서
 * 나왔는지 보존한다.
 * <p>
 * <b>발행하는 곳</b> — {@code APIbasedSyncService}(경기 등록, 일정 동기화에서 새 경기·킥오프·상태 변경, 추적할 선수가 없어 경기를 지웠을 때),
 * {@code LiveEventPollingScheduler.publishScheduleChange}(폴링으로 킥오프·상태가 바뀌었을 때).
 * <b>받는 곳</b> — {@code FixturePreflightScheduler.reschedule}(커밋 뒤).
 *
 * @param fixtureId 내부 경기 ID
 * @param kickoffAt 저장이 끝난 최신 킥오프 시각
 */
public record FixtureScheduleChangedEvent(long fixtureId, Instant kickoffAt) {
}
