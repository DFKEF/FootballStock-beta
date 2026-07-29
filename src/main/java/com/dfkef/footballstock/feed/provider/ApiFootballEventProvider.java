package com.dfkef.footballstock.feed.provider;

import org.springframework.stereotype.Component;

/**
 * API-Football 라이브 이벤트 어댑터 — <b>스트레치 (D29)</b>, MVP는 Replay·Manual로 완결.
 * <p>
 * 다른 두 provider와 달리 이쪽은 pull이다: 상대 서버에 물어봐야만 데이터가 오므로
 * {@code LiveEventPollingScheduler}가 3~5분 주기로 깨워준다 (Replay·Manual은 push라
 * 스케줄러가 없다).
 * <p>
 * 현재 시즌 라이브에는 Pro 플랜($19/월)이 필요하다 — 무료 티어는 시즌 2022~2024만
 * 열린다 (실측 2026-07, D29).
 */
@Component
public class ApiFootballEventProvider implements MatchEventProvider {

    @Override
    public String providerKey() {
        return "API_FOOTBALL";
    }

    /**
     * LIVE 상태인 경기 하나의 이벤트를 가져와 ingest한다.
     * <p>
     * TODO 5단계 이후 스트레치 (D29): {@code GET /fixtures/events?fixture={id}}로
     * 골·카드·교체·VAR 타임라인을 받는다. 평점·선방 등 경기별 집계값은
     * {@code /fixtures/players} 응답에서 {@code PlayerMatchStat}으로 별도 저장한다 (§8.2).
     * <ol>
     *   <li>응답의 사건을 {@link NormalizedEvent}로 정규화 — 카드 {@code detail}은
     *       {@code YELLOW_CARD}/{@code RED_CARD}에 1:1로 매핑한다
     *       {@code externalEventId}는 응답 필드 조합으로 결정적으로 생성해
     *       재폴링 시 같은 값이 나오게 한다(멱등의 전제)
     *   <li>선수 번호는 {@code player.external_player_id}로 우리 선수와 대응
     *       (경기 번호와 같은 정본 규약 — §5)
     *   <li>{@code EventIngestService.ingest()}로 밀어넣는다 — 중복은
     *       {@code UNIQUE(provider, external_event_id)}가 걸러준다
     * </ol>
     *
     * @param fixtureId 폴링 대상 경기 ID (내부 ID)
     */
    public void pollFixture(long fixtureId) {
        throw new UnsupportedOperationException("TODO 5단계 이후 스트레치 (D29)");
    }
}
