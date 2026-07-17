package com.dfkef.footballstock.feed.provider;

import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * MVP 핵심 개발 도구 (§8.1) — 지난 시즌 실경기 이벤트 시퀀스 JSON 픽스처를
 * 90분→3분(배속 조절)으로 압축 재생. 뉴스 이벤트(D17)도 픽스처에 포함 가능.
 * 봇·체결·배당 반복 테스트와 데모의 심장.
 */
@Component
@RequiredArgsConstructor
public class ReplayProvider implements MatchEventProvider {

    private final Clock clock;
    // TODO Week 3: EventIngestService 주입, 픽스처 JSON 로딩(resources/replay/*.json)

    @Override
    public String providerKey() {
        return "REPLAY";
    }

    public void start(long fixtureId, int speedMultiplier) {
        // TODO Week 3: 픽스처 로드 → 스케줄에 따라 ingest — 시간은 반드시 clock 경유 (§6.4)
        throw new UnsupportedOperationException("TODO Week 3");
    }

    public void stop(long fixtureId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
