package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Watchlist;
import com.dfkef.footballstock.market.domain.WatchlistId;
import org.springframework.data.jpa.repository.JpaRepository;

/** 관심 종목 저장소. */
public interface WatchlistRepository extends JpaRepository<Watchlist, WatchlistId> {
}
