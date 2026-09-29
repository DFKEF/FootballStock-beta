package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.provider.dto.NormalizedEvent;
import com.dfkef.footballstock.feed.service.EventIngestService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 관리자 REST 직접 입력 — 라이브 데모 즉흥 연출(게임마스터 도구).
 * <p>
 * 관리자가 보낸 이벤트·뉴스에서 provider({@code MANUAL})와 경기 번호를 이 클래스가 강제한 뒤 {@code EventIngestService.ingest}로 넘긴다.
 * <b>호출하는 곳</b> — {@code AdminManualFeedController}({@code POST /api/admin/manual/fixtures/{fixtureId}/events},
 * {@code POST /api/admin/manual/players/{externalPlayerId}/news}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ManualProvider implements MatchEventProvider {

    private final EventIngestService eventIngestService;

    @Override
    public String providerKey() {
        return "MANUAL";
    }

    /**
     * 관리자가 입력한 이벤트 한 건을 수신한다 — {@code AdminManualFeedController}의 위임 대상.
     * <p>
     * 다른 두 provider와 달리 이쪽은 push다: 관리자가 REST로 밀어넣는 순간이 곧 수신 시각이라
     * 폴링도 타이머도 없다. {@code externalEventId}는 사람이 붙인다 (NormalizedEvent javadoc) —
     * 이 값이 비면 {@code UNIQUE(provider, external_event_id)} 멱등이 서지 않으므로 입구에서 막는다.
     *
     * @param fixtureId 대상 경기 ID (내부 ID)
     * @param event     관리자가 입력한 이벤트
     */
    public void submitEvent(long fixtureId, NormalizedEvent event) {
        // 수기 이벤트도 재전송 멱등성을 보장할 식별 키가 있어야 한다.
        if (event.externalEventId() == null || event.externalEventId().isBlank()) {
            throw new IllegalArgumentException("externalEventId is required for manual events");
        }

        // provider와 경기 번호는 요청 본문을 믿지 않고 이 경로가 강제한다.
        eventIngestService.ingest(new NormalizedEvent(
                providerKey(),
                event.externalEventId(),
                fixtureId,
                event.externalPlayerId(),
                event.externalTeamId(),
                event.playerName(),
                event.eventType(),
                event.minute(),
                event.supersedesExternalEventId()));
        log.info("Manual fixture event submitted: fixtureId={}, externalEventId={}, eventType={}",
                fixtureId, event.externalEventId(), event.eventType());
    }

    /**
     * 경기와 무관한 선수 뉴스 한 건을 수신한다.
     *
     * @param externalPlayerId 대상 선수 외부 번호
     * @param event            관리자가 입력한 뉴스 이벤트
     */
    public void submitNews(long externalPlayerId, NormalizedEvent event) {
        // 수기 뉴스도 재전송 멱등성을 보장할 식별 키가 있어야 한다.
        if (event.externalEventId() == null || event.externalEventId().isBlank()) {
            throw new IllegalArgumentException("externalEventId is required for manual news");
        }

        // provider와 선수 번호를 강제하고 경기·팀 정보는 뉴스에 남기지 않는다.
        eventIngestService.ingest(new NormalizedEvent(
                providerKey(),
                event.externalEventId(),
                null,
                externalPlayerId,
                null,
                event.playerName(),
                event.eventType(),
                null,
                event.supersedesExternalEventId()));
        log.info("Manual news submitted: externalPlayerId={}, externalEventId={}, eventType={}",
                externalPlayerId, event.externalEventId(), event.eventType());
    }
}
