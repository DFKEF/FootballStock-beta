package com.dfkef.footballstock.feed.provider.dto;

import com.dfkef.footballstock.player.domain.MatchSide;

/**
 * 경기 한 건의 선수별 스탯 라인 — 모든 소스가 이 모양으로 정규화된다.
 * <p>
 * <b>결장자도 0인 행을 만든다</b> — 결장은 0점으로 포함하며(D26), 행이 항상 있으면
 * {@code DividendService.settle}에서 "스탯 라인 없음" 분기가 사라진다.
 * <p>
 * {@code externalPlayerId}는 provider 쪽 선수 번호다. 상장 종목 조회는 provider가 아니라
 * {@code StatIngestService}가 공통으로 수행한다 — 이벤트 경로와 같은 원칙이다 (D48).
 * <p>
 * <b>만드는 곳</b> — {@code ApiFootballMatchStatProvider.normalize}, {@code ReplayMatchStatProvider}(JSON {@code stats}·{@code ratingSnapshots}),
 * 관리자 스탯 요청 본문({@code ManualStatSnapshot}).
 * <b>쓰는 곳</b> — {@code StatIngestService.ingest}(배당 입력 저장)와 {@code BotInputLifecycle.updateRating}(봇 평점 메모리).
 * 같은 목록이 두 곳에 함께 흐른다.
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
public record StatLine(
        long externalPlayerId,
        long externalTeamId,
        int minutes,
        int goals,
        int assists,
        Integer ratingMilli,
        int redCards,
        MatchSide teamSide
) {
    /**
     * 봇 평점 판단에서는 미출전 0점만 제외한다. 스탯 원본과 경기·팀 정보는 그대로 유지한다.
     * <p>예: 0분·평점 0이면 null, 0분·평점 null이면 null, 30분·평점 6.8이면 6800.
     * <p><b>호출하는 곳</b>: {@code LiveEventPollingScheduler}(라이브 수집), {@code ManualMatchStatProvider}, {@code ReplayProvider}.
     */
    public Integer ratingMilliForBot() {
        return minutes == 0 && Integer.valueOf(0).equals(ratingMilli)
                ? null
                : ratingMilli;
    }
}
