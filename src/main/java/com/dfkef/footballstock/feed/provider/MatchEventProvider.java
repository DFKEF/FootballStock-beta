package com.dfkef.footballstock.feed.provider;

/**
 * §8.1 Provider 추상화 — Replay / Manual (MVP 필수), ApiFootball (스트레치, D29).
 * 각 구현이 이벤트를 만들어 EventIngestService.ingest()로 밀어넣는다.
 */
public interface MatchEventProvider {

    String providerKey();
}
