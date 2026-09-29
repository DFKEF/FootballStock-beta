package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.FixtureListedPlayer;
import com.dfkef.footballstock.feed.domain.FixtureListedPlayerId;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/** 경기별 배당 대상 명단 저장소. */
public interface FixtureListedPlayerRepository
        extends JpaRepository<FixtureListedPlayer, FixtureListedPlayerId> {

    /**
     * 경기의 배당 대상 명단을 선수 ID 오름차순으로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code FixtureRosterService.findRoster}(스탯 저장·FT·사전 확인이 이 경로로 읽는다), {@code FixtureSettlementService.settleFixture}.
     *
     * @param fixtureId 내부 경기 ID
     * @return 결장 행 생성과 선수별 정산 순서가 고정된 명단
     */
    List<FixtureListedPlayer> findByFixtureIdOrderByPlayerIdAsc(long fixtureId);

    /**
     * 자동 일정 재동기화 전에 한 경기의 기존 대상 명단을 비운다.
     * <p>
     * <b>호출하는 곳</b> — {@code FixtureRosterService.replaceRoster}(자동 재동기화),
     * {@code FixtureRosterService.registerManual}(관리자 명단 교체 — 지운 뒤 {@code flush}하고 새로 저장).
     *
     * @param fixtureId 명단을 다시 만들 내부 경기 ID
     */
    void deleteByFixtureId(long fixtureId);
}
