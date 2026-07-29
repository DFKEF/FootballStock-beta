package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.DividendPayout;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DividendPayoutRepository extends JpaRepository<DividendPayout, Long> {

    boolean existsByFixtureIdAndPlayerId(Long fixtureId, Long playerId);
}
