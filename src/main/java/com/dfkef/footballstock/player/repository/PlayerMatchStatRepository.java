package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.domain.PlayerMatchStatId;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PlayerMatchStatRepository extends JpaRepository<PlayerMatchStat, PlayerMatchStatId> {

    /** 배당 정산이 S의 입력을 읽는 통로 — {@code DividendService.settle}이 이 행 하나만 본다. */
    Optional<PlayerMatchStat> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);
}
