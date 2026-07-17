package com.dfkef.footballstock.feed.provider;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 관리자 REST 직접 입력 (§8.1) — 라이브 데모 즉흥 연출(게임마스터 도구). */
@Component
@RequiredArgsConstructor
public class ManualProvider implements MatchEventProvider {

    // TODO Week 3: EventIngestService 주입 — AdminFixtureController가 이걸 통해 주입

    @Override
    public String providerKey() {
        return "MANUAL";
    }
}
