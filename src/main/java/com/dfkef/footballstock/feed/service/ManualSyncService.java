package com.dfkef.footballstock.feed.service;

import org.springframework.stereotype.Service;

/**
 * 관리자 수기 경기 등록 — <b>MVP 필수.</b> 라이브 데모용 게임마스터 도구.
 * <p>
 * 입구는 {@code AdminFixtureController.registerFixture}
 * ({@code POST /api/admin/fixtures})다. 수기 입력도 정본 경기 번호(API-Football
 * 번호 체계, §5)를 찾아서 등록한다 — 공식 클럽 경기만 다루므로(D36) 번호가
 * 항상 존재하고, API-Football에 없는 합성 경기만 {@code SYN-} 접두사를 쓴다.
 */
@Service
public class ManualSyncService implements FixtureSyncService {

    @Override
    public String sourceKey() {
        return "MANUAL";
    }

    /**
     * {@inheritDoc}
     * <p>
     * TODO Week 3: 공통 검증 후 INSERT — {@code provider = MANUAL}.
     * 같은 정본 번호 재등록(예: API 장애로 수동 전환하며 이미 있는 경기를
     * 다시 입력)은 UNIQUE 위반으로 시끄럽게 실패한다 — 의도된 동작 (§5).
     */
    @Override
    public long registerFixture(FixtureDraft draft) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
