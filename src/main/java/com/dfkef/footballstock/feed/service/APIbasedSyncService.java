package com.dfkef.footballstock.feed.service;

import org.springframework.stereotype.Service;

/**
 * API-Football 기반 경기 등록 — <b>스트레치 (D29)</b>.
 * <p>
 * 다가오는 경기 목록을 주기적으로 당겨와 등록하고, 킥오프가 가까워지면
 * {@code ApiFootballFixtureOddsProvider}로 odds를 스냅샷한다. MVP에서는
 * 이 경로 없이 Replay·Manual 등록으로 완결한다.
 */
@Service
public class APIbasedSyncService implements FixtureSyncService {

    @Override
    public String sourceKey() {
        return "API_FOOTBALL";
    }

    /**
     * {@inheritDoc}
     * <p>
     * TODO 5단계 이후 스트레치 (D29): 공통 검증 후 INSERT — {@code provider = API_FOOTBALL}.
     */
    @Override
    public long registerFixture(FixtureDraft draft) {
        throw new UnsupportedOperationException("TODO 5단계 이후 스트레치 (D29)");
    }

    /**
     * 다가오는 경기를 한 바퀴 동기화한다.
     * <p>
     * TODO 5단계 이후 스트레치 (D29):
     * <ol>
     *   <li>{@code GET /fixtures?league={id}&next={n}}으로 예정 경기 목록 조회
     *   <li>대상 대회 필터(D36) 통과분만 {@link #registerFixture}로 등록 —
     *       이미 있는 경기는 UNIQUE가 걸러준다
     *   <li>킥오프 임박 경기는 odds 스냅샷 시도
     *       ({@code ApiFootballFixtureOddsProvider}, 킥오프 전 검증 포함)
     * </ol>
     *
     * @return 새로 등록된 경기 수
     */
    public int syncUpcoming() {
        throw new UnsupportedOperationException("TODO 5단계 이후 스트레치 (D29)");
    }
}
