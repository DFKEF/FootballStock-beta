package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Trade;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TradeRepository extends JpaRepository<Trade, Long> {

    /** 기준가(D16 밴드)·시가평가·시총 표시에 쓰는 최근 체결가. 없으면 상장가 폴백. */
    Optional<Trade> findTopByPlayerIdOrderByIdDesc(Long playerId);

    List<Trade> findTop50ByPlayerIdOrderByIdDesc(Long playerId);
}
