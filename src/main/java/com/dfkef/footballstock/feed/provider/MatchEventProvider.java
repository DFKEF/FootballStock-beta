package com.dfkef.footballstock.feed.provider;

/**
 * 경기 데이터 provider 추상화 (§8.1) — Replay·Manual(MVP 필수), ApiFootball(스트레치, D29).
 * 각 구현은 이벤트를 만들어 {@code EventIngestService.ingest()}로 밀어넣는다.
 */
public interface MatchEventProvider {

    /**
     * 이벤트 공급자를 식별하는 안정적인 키를 반환한다.
     *
     * @return provider를 식별하는 키 (예: {@code "REPLAY"}, {@code "MANUAL"})
     */
    String providerKey();
}
