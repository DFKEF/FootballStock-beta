package com.dfkef.footballstock.feed.service;

import com.dfkef.footballstock.feed.provider.NormalizedEvent;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.feed.repository.PlayerMatchEventRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 전 provider 공통 깔때기 — 멱등·정정 처리 후 저장, FT면 배당 스냅샷 트리거. */
@Service
@RequiredArgsConstructor
public class EventIngestService {

    private final PlayerMatchEventRepository eventRepository;
    private final FixtureRepository fixtureRepository;
    private final Clock clock;
    // TODO Week 3: DividendService 주입 (FT → onFullTime)

    /**
     * TODO Week 3:
     *   1. UNIQUE(provider, external_event_id) 중복이면 무시 (§5 멱등성)
     *   2. supersedesExternalEventId → 내부 id 해석해 체인 연결 (VAR 취소 등)
     *   3. INSERT (receivedAt은 clock)
     *   4. FT 판정 시 fixture.status=FINISHED + DividendService.onFullTime()
     */
    public void ingest(NormalizedEvent event) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
