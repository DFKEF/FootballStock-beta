package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 전 provider 공통 깔때기 — 멱등·정정 처리 후 저장하고, FT면 배당 스냅샷을 트리거한다. */
@Service
@RequiredArgsConstructor
public class EventIngestService {

    private final PlayerMatchEventRepository eventRepository;
    private final FixtureRepository fixtureRepository;
    private final Clock clock;
    // TODO Week 3: DividendService 주입 (FT → onFullTime)

    /**
     * 정규화된 이벤트 하나를 수신·저장한다.
     * <p>
     * TODO Week 3:
     * <ol>
     *   <li>{@code UNIQUE(provider, external_event_id)} 중복이면 무시 (§5 멱등성)
     *   <li>{@code supersedesExternalEventId}를 내부 id로 해석해 체인을 연결한다
     *       (VAR 취소 등)
     *   <li>INSERT ({@code receivedAt}은 주입된 {@link Clock}으로)
     *   <li>FT로 판정되면 {@code fixture.status = FINISHED} 처리 후
     *       {@code DividendService.onFullTime()} 호출
     * </ol>
     *
     * @param event provider가 정규화해 넘긴 이벤트
     */
    public void ingest(NormalizedEvent event) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
