package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerMatchEventRepository extends JpaRepository<PlayerMatchEvent, Long> {

    boolean existsByProviderAndExternalEventId(String provider, String externalEventId);

    List<PlayerMatchEvent> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    // TODO Week 3: 유효 이벤트 집합 — supersede 체인의 말단만 (배당 계산 입력, §5 설계 노트)
}
