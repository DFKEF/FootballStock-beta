package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.DividendEntitlement;
import com.dfkef.footballstock.economy.domain.DividendEntitlementId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** FT 시점에 확정한 회원별 배당 대상 수량을 저장하고 조회하는 저장소. */
public interface DividendEntitlementRepository extends JpaRepository<DividendEntitlement, DividendEntitlementId> {

    /**
     * 한 경기·선수의 배당 대상 회원과 확정 수량을 조회한다.
     *
     * @param fixtureId 내부 경기 ID
     * @param playerId 내부 선수 ID
     * @return FT 시점에 확정된 회원별 배당 대상
     */
    List<DividendEntitlement> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);
}
