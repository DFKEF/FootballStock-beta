package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.Fixture;
import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.player.domain.MatchSide;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 경기 일정·상태 전이·사용자 보유 경기 화면에 필요한 조회를 제공하는 저장소. */
public interface FixtureRepository extends JpaRepository<Fixture, Long> {

    /**
     * 공급자가 부여한 경기 번호로 내부 경기를 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code APIbasedSyncService}(관리자 API 경기 등록의 기존 경기 확인, 일정 동기화 {@code upsertFixture}).
     *
     * @param externalFixtureId 외부 경기 번호
     * @return 이미 등록된 경기. 없으면 빈 값
     */
    Optional<Fixture> findByExternalFixtureId(String externalFixtureId);

    /**
     * 서버 기동 시 30분 전 단발 작업을 복구할 경기를 킥오프·ID 순으로 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code FixtureRecheckScheduler.restoreScheduledTasks}(기동 뒤 예약 복구),
     * {@code APIbasedSyncService.updateScheduledFixtureRosters}(예정 경기 명단 재정리).
     *
     * @param provider 경기 공급자
     * @param status 복구할 상태. 현재 호출자는 {@code SCHEDULED}를 전달한다
     * @return 예약 복구 순서가 고정된 경기 목록
     */
    List<Fixture> findByProviderAndStatusOrderByKickoffAtAscIdAsc(
            String provider,
            FixtureStatus status
    );

    /**
     * 이미 시작된 LIVE 경기와 폴링 진입 시각에 도달한 SCHEDULED 경기를 함께 조회한다.
     * <p>
     * {@code scheduledThrough}은 현재 시각에 리드 타임을 더한 값이다. 이 쿼리는 설정 주기마다
     * 실행되는 스윕의 후보를 고를 뿐, 특정 시각에 작업을 예약하지 않는다. 과거 하한을
     * 두지 않으므로 서버 중단 중 시작·종료된 SCHEDULED 경기도 재기동 후 다시 조회된다.
     * <p>
     * w 없는 경기도 폴링은 계속한다. 배당률 유무는 조회 대상에서 제외하는 조건이 아니라,
     * {@code SCHEDULED → LIVE·FINISHED} 상태를 올리는 순간에 검사한다 (§5.5).
     * <p>
     * <b>호출하는 곳</b> — {@code LiveEventPollingScheduler.pollLiveFixtures}(폴링 회차마다).
     *
     * @param provider 경기 공급자
     * @param scheduledStatus 폴링 진입 전 상태
     * @param liveStatus 계속 폴링할 진행 상태
     * @param scheduledThrough 이 시각까지 킥오프하는 예정 경기를 포함하는 조회 상한
     * @return 킥오프·ID 순으로 정렬된 폴링 후보
     */
    @Query("""
            SELECT fixture
            FROM Fixture fixture
            WHERE fixture.provider = :provider
              AND (
                    fixture.status = :liveStatus
                    OR (
                        fixture.status = :scheduledStatus
                        AND fixture.kickoffAt <= :scheduledThrough
                    )
              )
            ORDER BY fixture.kickoffAt, fixture.id
            """)
    List<Fixture> findPollingCandidates(
            @Param("provider") String provider,
            @Param("scheduledStatus") FixtureStatus scheduledStatus,
            @Param("liveStatus") FixtureStatus liveStatus,
            @Param("scheduledThrough") Instant scheduledThrough
    );

    /**
     * 지정 provider의 폴링 대상 경기를 킥오프 시간창 안에서 조회한다.
     * <p>
     * 현재 운영 코드와 테스트에서 호출하는 곳은 없다. 폴링 후보 조회는 {@link #findPollingCandidates}가 맡는다.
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
     * 정산 보류·진행·종료 순으로, 같은 우선순위에서는 최근 경기부터 조회한다.
     * 그 밖의 상태(예정·취소 등)는 맨 뒤에 같은 순서로 붙는다. 관리자가 손볼 경기를 위에 두려는 순서다.
     * <p><b>호출하는 곳</b>: {@code AdminFixtureController.getFixtures}.
     */
    @Query(value = """
        SELECT fixture.*
        FROM fixture
        ORDER BY CASE status
                     WHEN 'SETTLEMENT_HELD' THEN 1
                     WHEN 'LIVE' THEN 2
                     WHEN 'FINISHED' THEN 3
                     ELSE 999
                 END ASC,
                 kickoff_at DESC,
                 id ASC
        """, nativeQuery = true)
    List<Fixture> findAllByStatusPriority();

    /**
     * 정정 유예가 지난 정산 대상 경기를 조회한다.
     * <p>
     * <b>호출하는 곳</b> — {@code FixtureSettlementService.findDueFixtureIds}(1분마다 정산 대상 확인).
     *
     * @param status 대상 상태 — {@code FINISHED}
     * @param finishedBefore 이 시각 이전에 종료 처리된 경기만 (유예 만료)
     * @return 정산 대상 경기 목록
     */
    List<Fixture> findByStatusAndFinishedAtBefore(FixtureStatus status, Instant finishedBefore);

    /**
     * 경기 하나의 상태 전이와 정산을 직렬화하기 위해 쓰기 락과 함께 조회한다.
     * <p>
     * <b>호출하는 곳</b> — 경기 상태를 바꾸거나 동결 값을 읽는 경로 대부분: {@code EventIngestService.onFullTime},
     * {@code FixtureSettlementService}, {@code FixtureSaveService}, {@code FixtureRosterService.registerManual},
     * {@code APIbasedSyncService}, {@code LiveEventPollingScheduler.pollFixture}, {@code DividendService}(지급 때 w 읽기).
     *
     * @param id 내부 경기 ID
     * @return 잠근 경기. 존재하지 않으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Fixture> findWithLockById(Long id);

    /** 선수 명단에 연결된 가장 가까운 예정 경기 한 건을 조회한다. */
    @Query("""
            SELECT fixture AS fixture,
                   fixturePlayer.teamSide AS side
            FROM Fixture fixture, FixtureListedPlayer fixturePlayer
            WHERE fixturePlayer.fixtureId = fixture.id
              AND fixturePlayer.playerId = :playerId
              AND fixture.status = :status
              AND fixture.kickoffAt >= :now
            ORDER BY fixture.kickoffAt, fixture.id
            """)
    List<NextFixtureRow> findNextFixtures(
            @Param("playerId") long playerId,
            @Param("status") FixtureStatus status,
            @Param("now") Instant now,
            Pageable pageable);

    /**
     * 회원이 현재 보유한 선수 중 지정한 UTC 구간에 경기가 있는 선수만 조회한다.
     * 한 경기에 보유 선수가 여러 명이면 경기 정보가 반복되며 서비스에서 경기별로 묶는다.
     * <p>
     * <b>호출하는 곳</b> — {@code HoldingQueryService}(오늘 보유 선수 경기 화면).
     *
     * @param memberId 조회할 회원 ID
     * @param kickoffFrom 조회 시작 시각(포함)
     * @param kickoffTo 조회 종료 시각(미포함)
     * @return 경기·보유 선수 조합으로 펼친 화면용 행
     */
    @Query(value = """
            SELECT fixture.id AS fixtureId,
                   fixture.competition AS competition,
                   fixture.home_team AS homeTeam,
                   fixture.away_team AS awayTeam,
                   DATE_FORMAT(fixture.kickoff_at, '%Y-%m-%dT%H:%i:%s.%fZ') AS kickoffAt,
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

    /** 오늘 경기 화면에서 경기와 회원 보유 선수를 한 행으로 펼친 조회 결과. */
    interface TodayHoldingFixtureRow {
        /**
         * 경기의 내부 ID를 반환한다.
         * @return 내부 경기 ID
         */
        Long getFixtureId();

        /**
         * 경기의 대회 이름을 반환한다.
         * @return 대회 이름
         */
        String getCompetition();

        /**
         * 경기의 홈팀 이름을 반환한다.
         * @return 홈팀 이름
         */
        String getHomeTeam();

        /**
         * 경기의 원정팀 이름을 반환한다.
         * @return 원정팀 이름
         */
        String getAwayTeam();

        /**
         * 경기의 킥오프 시각을 반환한다.
         * @return 킥오프 시각
         */
        Instant getKickoffAt();

        /**
         * 경기의 내부 상태 이름을 반환한다.
         * @return 경기 상태 이름
         */
        String getFixtureStatus();

        /**
         * 회원이 보유한 선수의 내부 ID를 반환한다.
         * @return 내부 선수 ID
         */
        Long getPlayerId();

        /**
         * 화면에 표시할 선수 이름을 반환한다.
         * @return 선수 이름
         */
        String getPlayerName();

        /**
         * 주문 예약을 제외한 보유 수량을 반환한다.
         * @return 보유 수량
         */
        Long getQuantity();

        /**
         * 매도 주문에 예약된 수량을 반환한다.
         * @return 예약 수량
         */
        Long getLockedQuantity();
    }

    /** 선수 상세의 다음 경기 응답에 필요한 최소 조회 결과. */
    interface NextFixtureRow {
        Fixture getFixture();

        MatchSide getSide();
    }
}
