package com.dfkef.footballstock.feed.provider;

import org.springframework.stereotype.Component;

/**
 * 관리자 수기 odds — <b>MVP 필수.</b> {@code ManualProvider}(이벤트 수기 입력)의 odds판.
 * <p>
 * 이 구현체는 pull 메서드가 없다 — odds가 REST로 <b>밀려들어오기</b> 때문이다.
 * 실제 입구는 {@code AdminManualFeedController.snapshotOdds}
 * ({@code POST /api/admin/manual/fixtures/{fixtureId}/odds})이고, 그 경로가 이 provider의
 * {@link #providerKey()}를 {@code Fixture.oddsSource}에 남긴다.
 * 라이브 데모에서 API 없이 즉석으로 경기를 꾸밀 때 쓰는 게임마스터 도구다.
 * <p>
 * <b>키를 쓰는 곳</b> — {@code AdminManualFeedController.snapshotOdds}, {@code ManualSyncService.registerFixture(FixtureDraft, OddsQuote)}가
 * {@code oddsSource}로 기록한다.
 */
@Component
public class ManualFixtureOddsProvider implements FixtureOddsProvider {

    @Override
    public String providerKey() {
        return "MANUAL";
    }
}
