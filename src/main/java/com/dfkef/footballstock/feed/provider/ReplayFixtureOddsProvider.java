package com.dfkef.footballstock.feed.provider;

import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 리플레이 픽스처 odds — <b>MVP 필수.</b> 픽스처 JSON에 구워진 odds를 읽는다.
 * <p>
 * 리플레이 경기(§8.1)는 이벤트뿐 아니라 그 경기의 실제 킥오프 전 odds도 JSON에
 * 함께 저장해 둔다. 재생 준비 단계에서 이 값을 읽어 스냅샷하면, 같은 픽스처를
 * 몇 번 재생해도 같은 {@code w}가 나온다 — 반복 테스트·밸런싱의 전제 조건.
 */
@Component
public class ReplayFixtureOddsProvider implements FixtureOddsProvider {

    @Override
    public String providerKey() {
        return "REPLAY";
    }

    /**
     * 픽스처 JSON에서 구워진 odds를 읽는다.
     * <p>
     * TODO Week 3: {@code resources/replay/*.json}의 odds 블록을 파싱해 반환.
     * odds 블록이 없는 픽스처면 empty — 호출부({@code ReplayBasedSyncService})가
     * Elo 폴백 또는 관리자 수기로 넘긴다.
     *
     * @param externalFixtureId 정본 경기 번호 (리플레이도 API-Football 번호를 쓴다, §5)
     * @return JSON에 구워진 킥오프 전 odds. 없으면 empty
     */
    public Optional<OddsQuote> readFromFixtureFile(String externalFixtureId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
