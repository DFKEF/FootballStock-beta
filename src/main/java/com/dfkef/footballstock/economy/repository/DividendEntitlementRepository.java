package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.DividendEntitlement;
import com.dfkef.footballstock.economy.domain.DividendEntitlementId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DividendEntitlementRepository extends JpaRepository<DividendEntitlement, DividendEntitlementId> {

    List<DividendEntitlement> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);
}
