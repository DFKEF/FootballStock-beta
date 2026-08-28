package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface FixtureRepository extends JpaRepository<Fixture, Long> {

    /**
     * 지정 provider의 폴링 대상 경기를 킥오프 시간창 안에서 조회한다.
     *
     * @param provider 수집 provider
     * @param statusList 폴링할 경기 상태
     * @param kickoffFrom 킥오프 시간창 시작
     * @param kickoffTo 킥오프 시간창 끝
     * @return 상태·시간 조건에 맞는 경기 목록
     */
    List<Fixture> findByProviderAndStatusInAndKickoffAtBetween(
            String provider,
            List<FixtureStatus> statusList,
            Instant kickoffFrom,
            Instant kickoffTo
    );

    /**
     * 정정 유예가 지난 정산 대상 경기를 조회한다.
     *
     * @param status 대상 상태 — {@code FINISHED}
     * @param finishedBefore 이 시각 이전에 종료 처리된 경기만 (유예 만료)
     * @return 정산 대상 경기 목록
     */
    List<Fixture> findByStatusAndFinishedAtBefore(FixtureStatus status, Instant finishedBefore);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Fixture> findWithLockById(Long id);

    /**
     * 회원이 현재 보유한 선수 중 지정한 UTC 구간에 경기가 있는 선수만 조회한다.
     * 한 경기에 보유 선수가 여러 명이면 경기 정보가 반복되며 서비스에서 경기별로 묶는다.
     */
    @Query(value = """
            SELECT fixture.id AS fixtureId,
                   fixture.competition AS competition,
                   fixture.home_team AS homeTeam,
                   fixture.away_team AS awayTeam,
                   fixture.kickoff_at AS kickoffAt,
                   fixture.status AS fixtureStatus,
                   player.id AS playerId,
                   player.name AS playerName,
                   holding.quantity AS quantity,
                   holding.locked_quantity AS lockedQuantity
            FROM fixture
            JOIN fixture_listed_player AS fixture_player
              ON fixture_player.fixture_id = fixture.id
            JOIN holding
              ON holding.player_id = fixture_player.player_id
             AND holding.member_id = :memberId
            JOIN player ON player.id = fixture_player.player_id
            WHERE holding.quantity + holding.locked_quantity > 0
              AND fixture.kickoff_at >= :kickoffFrom
              AND fixture.kickoff_at < :kickoffTo
            ORDER BY fixture.kickoff_at, fixture.id, player.id
            """, nativeQuery = true)
    List<TodayHoldingFixtureRow> findTodayHoldingFixtureRows(
            @Param("memberId") long memberId,
            @Param("kickoffFrom") Instant kickoffFrom,
            @Param("kickoffTo") Instant kickoffTo);

    interface TodayHoldingFixtureRow {
        Long getFixtureId();

        String getCompetition();

        String getHomeTeam();

        String getAwayTeam();

        Instant getKickoffAt();

        String getFixtureStatus();

        Long getPlayerId();

        String getPlayerName();

        Long getQuantity();

        Long getLockedQuantity();
    }
}
