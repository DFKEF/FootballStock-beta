package com.dfkef.footballstock.feed.provider;

import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * MVP 핵심 개발 도구 (§8.1).
 * <p>
 * 지난 시즌 실경기 이벤트 시퀀스를 JSON 픽스처로 저장해두고 90분을 3분으로
 * (배속 조절 가능) 압축 재생한다.<br>뉴스 이벤트(D17)도 픽스처에 포함할 수 있다.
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

    /**
     * 리플레이를 시작한다.
     * <p>
     * TODO Week 3: 픽스처를 로드해 스케줄에 따라 ingest한다 — 시간 접근은 반드시
     * 주입된 {@link Clock}을 거쳐야 한다 (§6.4).
     *
     * @param fixtureId      재생할 경기 ID
     * @param speedMultiplier 배속 (예: {@code 30}이면 30배속)
     */
    public void start(long fixtureId, int speedMultiplier) {
        throw new UnsupportedOperationException("TODO Week 3");
    }

    /**
     * 리플레이를 정지한다.
     * <p>
     * TODO Week 3: 구현.
     *
     * @param fixtureId 정지할 경기 ID
     */
    public void stop(long fixtureId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
