package com.dfkef.footballstock.feed.dto;

import com.dfkef.footballstock.feed.provider.dto.OddsQuote;

/**
 * 관리자 수기 경기 등록 요청 — 경기 정보와 킥오프 전 1X2 odds를 한 요청으로 받는다.
 * <p>
 * 수기 경기는 등록과 같은 트랜잭션에서 odds를 동결한다 (§5.5).
 * <p>
 * <b>쓰는 곳</b> — {@code AdminFixtureController.registerManualFixture}({@code POST /api/admin/fixtures/register/manual})
 * → {@code ManualSyncService.registerFixture(FixtureDraft, OddsQuote)}.
 *
 * @param draft 등록할 경기 정보. API 전용 외부 번호 세 개는 비워도 된다
 * @param odds  홈 승·무승부·원정 승 odds (× 1,000)
 */
public record ManualFixtureRegisterRequest(
        FixtureDraft draft,
        OddsQuote odds
) {
}
