package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerMatchEventRepository extends JpaRepository<PlayerMatchEvent, Long> {

    boolean existsByProviderAndExternalEventId(String provider, String externalEventId);

    List<PlayerMatchEvent> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    // TODO 5단계: 유효 이벤트 집합 — supersede 체인의 말단만.
    // 용도는 타임라인·봇 반응이다. 배당은 player_match_stat을 읽는다 (D45).
}
