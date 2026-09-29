package com.dfkef.footballstock.feed.provider;

/**
 * 경기 데이터 provider 추상화 (§8.1) — Replay·Manual(MVP 필수), ApiFootball(스트레치, D29).
 * 각 구현은 이벤트를 만들어 {@code EventIngestService.ingest()}로 밀어넣는다.
 * <p>
 * 이 인터페이스 타입으로 구현체를 모아 쓰는 곳은 없다. 구현체({@code ApiFootballEventProvider}·{@code ReplayProvider}·{@code ManualProvider})가
 * {@code PlayerMatchEvent.provider}에 남길 키를 같은 이름의 메서드로 갖게 하는 계약이다.
 */
public interface MatchEventProvider {

    /**
     * 이벤트 공급자를 식별하는 안정적인 키를 반환한다.
     *
     * @return provider를 식별하는 키 (예: {@code "REPLAY"}, {@code "MANUAL"})
     */
    String providerKey();
}
