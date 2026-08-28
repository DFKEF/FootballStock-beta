package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayerId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** 경기별 배당 대상 명단 저장소. */
public interface FixtureListedPlayerRepository
        extends JpaRepository<FixtureListedPlayer, FixtureListedPlayerId> {

    /** 그 경기의 배당 대상 명단을 선수 오름차순으로 조회한다 — 결장 행 생성 순서를 고정한다. */
    List<FixtureListedPlayer> findByFixtureIdOrderByPlayerIdAsc(long fixtureId);
}
