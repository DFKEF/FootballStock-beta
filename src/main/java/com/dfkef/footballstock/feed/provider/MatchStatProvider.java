package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.feed.provider.dto.StatLine;

/**
 * 경기별 선수 스탯 라인 소스 추상화 (§5.6) — {@link MatchEventProvider}의 스탯판.
 * <p>
 * 이벤트와 역할이 갈린다 (D45): 이벤트는 타임라인·봇 반응용이고, 스탯 라인은 FT 요약이자
 * 배당 계산 {@code S}의 입력이다. 90분 풀타임 선발은 교체 이벤트가 0건이라 이벤트만으로는
 * 출전 시간을 알 수 없고 평점도 이벤트가 아니라, 이 채널이 따로 있어야 한다.
 * <p>
 * 구현은 3종이다 — API-Football 통합 fixture의 {@code players}, 리플레이 JSON, 관리자 수기.
 * 세 소스 모두 원래 이 모양으로 데이터를 준다. {@code MatchEventProvider}처럼 얇게 유지한다:
 * 공통 계약은 "식별 키 + 표준 데이터 모양"뿐이고, 스탯을 얻는 방식은 구현체마다 다르다.
 * 이 인터페이스 타입으로 구현을 모아 쓰는 곳은 없다.
 * <p>
 * <b>저장용 스탯</b>은 API-Football의 FT 응답, 리플레이 종료, 관리자 수기 제출에서
 * {@code StatIngestService}로 들어간다. 같은 경기·선수를 다시 제출하면 복합 키 행을 갱신한다.
 * 정정 유예가 끝나면 {@code FixtureSettlementService.finalCheck}가 API-Football 경기의 스탯만 한 번 더 받아
 * 같은 행을 덮고, 수기·리플레이 경기는 다시 받지 않는다.
 * <p>
 * <b>봇용 라이브 평점</b>은 같은 {@link StatLine}을 사용하지만 DB에 저장하지 않고
 * {@code BotContextFactory}의 메모리 이력으로 흐른다. API-Football은 통합 폴링
 * 응답을 변환하고, Replay와 Manual은 각 입력 시점에 공급한다.
 */
public interface MatchStatProvider {

    /**
     * 스탯 공급자를 식별하는 안정적인 키를 반환한다.
     *
     * @return provider를 식별하는 키 (예: {@code "REPLAY"}, {@code "MANUAL"}, {@code "API_FOOTBALL"})
     */
    String providerKey();

}
