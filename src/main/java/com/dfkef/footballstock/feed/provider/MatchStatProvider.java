package com.dfkef.footballstock.feed.provider;

import com.dfkef.footballstock.player.domain.MatchSide;

/**
 * 경기별 선수 스탯 라인 소스 추상화 (§5.6) — {@link MatchEventProvider}의 스탯판.
 * <p>
 * 이벤트와 역할이 갈린다 (D45): 이벤트는 타임라인·봇 반응용이고, 스탯 라인은 FT 요약이자
 * 배당 계산 {@code S}의 입력이다. 90분 풀타임 선발은 교체 이벤트가 0건이라 이벤트만으로는
 * 출전 시간을 알 수 없고 평점도 이벤트가 아니라, 이 채널이 따로 있어야 한다.
 * <p>
 * 구현은 3종이다 — API-Football {@code /fixtures/players}, 리플레이 JSON, 관리자 수기.
 * 세 소스 모두 원래 이 모양으로 데이터를 준다. {@code MatchEventProvider}처럼 얇게 유지한다:
 * 공통 계약은 "식별 키 + 표준 데이터 모양"뿐이고, 스탯을 얻는 방식은 구현체마다 다르다.
 * <p>
 * <b>저장용 수집</b>은 경기당 2회다 (§5.6) — FT 직후 1회(경기별 기록·평점 화면용)와
 * 정정 유예 만료 시점 재수집 1회. 배당 정산은 후자만 읽는다.
 * <p>
 * <b>봇용 라이브 조회</b>는 이와 별개다 (2026-08-13, BOT-DESIGN §2.3 평점 밸브) —
 * 라이브 중 5분 주기로 API 구현체만 조회하며, 결과는 {@code player_match_stat}에
 * 저장하지 않고 인메모리 평점 맵으로만 흐른다. 라이브 조회는 이 인터페이스의 공통
 * 계약이 아니다: Replay는 시작 시 팀만 선공급(평점 null)하고, Manual은 제출 시점에
 * 공급한다.
 */
public interface MatchStatProvider {

    /**
     * @return provider를 식별하는 키 (예: {@code "REPLAY"}, {@code "MANUAL"}, {@code "API_FOOTBALL"})
     */
    String providerKey();

    /**
     * 경기 한 건의 선수별 스탯 라인 — 모든 소스가 이 모양으로 정규화된다.
     * <p>
     * <b>결장자도 0인 행을 만든다</b> — 결장은 0점으로 포함하며(D26), 행이 항상 있으면
     * {@code DividendService.settle}에서 "스탯 라인 없음" 분기가 사라진다.
     * <p>
     * {@code externalPlayerId}는 provider 쪽 선수 번호다. 상장 종목 조회는 provider가 아니라
     * {@code StatIngestService}가 공통으로 수행한다 — 이벤트 경로와 같은 원칙이다 (D48).
     *
     * @param externalPlayerId provider 쪽 선수 번호 (API-Football {@code player.id})
     * @param externalTeamId   provider 쪽 팀 번호 (API-Football {@code team.id})
     * @param minutes          출전 시간(분). 결장은 0
     * @param goals            득점 수
     * @param assists          도움 수
     * @param ratingMilli      경기 평점 × 1,000 (8.5 → {@code 8500}).
     *                         <b>{@code null}을 보존한다</b> — 짧은 교체 출전에서 정상적으로
     *                         비고, 6.5로 볼지 실패로 볼지는 소비자가 판단한다
     * @param redCards         레드카드 수
     * @param teamSide         뛴 쪽 — 배당의 홈·원정 {@code w} 선택 근거 (D36)
     */
    record StatLine(
            long externalPlayerId,
            long externalTeamId,
            int minutes,
            int goals,
            int assists,
            Integer ratingMilli,
            int redCards,
            MatchSide teamSide
    ) {
    }
}
