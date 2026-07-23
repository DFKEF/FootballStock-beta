package com.dfkef.footballstock.feed.service;

import org.springframework.stereotype.Service;

/**
 * 리플레이 픽스처 기반 경기 등록 — <b>MVP 필수.</b>
 * <p>
 * {@code resources/replay/*.json}의 경기 메타(팀·킥오프·정본 번호)를 읽어
 * fixture로 등록하고, JSON에 구워진 odds가 있으면
 * ({@code ReplayFixtureOddsProvider}) 함께 스냅샷한다.
 * {@code ReplayProvider.start()}로 재생을 시작하기 전에 이 등록이 먼저다 —
 * 이벤트는 fixture 행이 있어야 붙을 곳이 생긴다.
 */
@Service
public class ReplayBasedSyncService implements FixtureSyncService {

    @Override
    public String sourceKey() {
        return "REPLAY";
    }

    /**
     * {@inheritDoc}
     * <p>
     * TODO Week 3: 공통 검증 후 INSERT — {@code provider = REPLAY}.
     * 리플레이는 과거 실경기라 "킥오프가 미래" 검증 대신 재생용 가상 킥오프
     * 시각을 쓴다(주입된 Clock 기준) — 재생 시작 시점이 곧 킥오프.
     */
    @Override
    public long registerFixture(FixtureDraft draft) {
        throw new UnsupportedOperationException("TODO Week 3");
    }

    /**
     * 픽스처 파일 하나를 읽어 경기를 등록하고 재생 준비를 마친다.
     * <p>
     * TODO Week 3:
     * <ol>
     *   <li>JSON의 경기 메타 파싱 → {@link #registerFixture}
     *   <li>odds 블록이 있으면 {@code FixtureWeightCalculator}로 {@code w} 계산
     *       후 스냅샷 ({@code oddsSource = REPLAY})
     *   <li>없으면 스냅샷 생략 — 관리자 수기 또는 Elo 폴백으로 넘긴다
     * </ol>
     *
     * @param fixtureFileName {@code resources/replay/} 아래 파일 이름
     * @return 등록된 fixture ID
     */
    public long prepareFromFixtureFile(String fixtureFileName) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
