package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * 정규화 이벤트({@link PlayerMatchEvent}) 저장소.
 * <p>
 * "활성 이벤트"는 다른 이벤트의 {@code supersedes_event_id}가 가리키지 않는 체인 말단이다.
 * 배당은 이 표를 읽지 않는다(D45) — 배당 입력은 {@code player_match_stat}이다.
 */
public interface PlayerMatchEventRepository extends JpaRepository<PlayerMatchEvent, Long> {

    /** 같은 provider·외부 이벤트 키가 이미 저장됐는지 확인한다. {@code EventIngestService.ingest}가 중복 수신을 건너뛸 때 쓴다. */
    boolean existsByProviderAndExternalEventId(String provider, String externalEventId);

    /** provider·외부 이벤트 키로 이벤트 하나를 찾는다. {@code EventIngestService.ingest}가 정정 대상 키를 내부 행으로 바꿀 때 쓴다. */
    Optional<PlayerMatchEvent> findByProviderAndExternalEventId(String provider, String externalEventId);

    /** 경기·선수의 이벤트를 정정 여부와 상관없이 모두 읽는다. 현재 운영 코드와 테스트에서 호출하는 곳은 없다. */
    List<PlayerMatchEvent> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    /**
     * 경기 이벤트에 등장한 상장 선수 ID를 오름차순으로 읽는다.
     * <p>
     * FT 배당 스냅샷 대상. player가 null인 미상장 선수 이벤트는 내부 조인이 걸러낸다 (D48).
     * 선수 락 순서를 고정하려면 오름차순이어야 한다 (데드락 방지).
     * <p>
     * 현재 운영 코드와 테스트에서 호출하는 곳은 없다. FT 대상은 이벤트가 아니라
     * {@code fixture_listed_player} 명단({@code FixtureRosterService.findRoster})으로 정한다(D26).
     */
    @Query("""
                SELECT DISTINCT e.player.id FROM PlayerMatchEvent e
                WHERE e.fixture.id = :fixtureId
                ORDER BY e.player.id
            """)
    List<Long> findListedPlayerIdsByFixtureId(Long fixtureId);

    /**
     * 한 경기·provider의 활성 이벤트(정정되지 않은 말단)를 읽는다.
     * <p>
     * 봇 / 타임라인 용도. 배당은 player_match_stat을 읽는다.
     * <b>호출하는 곳</b> — {@code ApiFootballEventProvider.ingestSnapshot}(새 응답과 비교해 새 이벤트·정정 대상 찾기).
     */
    @Query(value = """
                SELECT e.* FROM player_match_event e
                WHERE
                    e.fixture_id = :fixtureId
                    AND e.provider = :provider
                    AND NOT EXISTS(
                        SELECT s_e.* FROM player_match_event AS s_e
                        WHERE s_e.supersedes_event_id = e.id
                    )
            """,
            nativeQuery = true)
    List<PlayerMatchEvent> findActiveEventsByFixtureIdAndProvider(Long fixtureId, String provider);

    /** 선수 한 명의 활성 이벤트를 수신 순서로 읽는다. 현재 운영 코드와 테스트에서 호출하는 곳은 없다. */
    @Query(value = """
                SELECT e.* FROM player_match_event AS e
                WHERE
                    player_id = :playerId
                    AND NOT EXISTS(
                        SELECT s_e.* FROM player_match_event AS s_e
                        WHERE s_e.supersedes_event_id = e.id
                    )
                ORDER BY received_at ASC, id ASC
            """,
    nativeQuery = true)
    List<PlayerMatchEvent> findActiveEventsByPlayerId(long playerId);

    /** 선수들의 이벤트가 있는 경기 ID를 중복 없이 읽는다(뉴스 제외). 현재 운영 코드와 테스트에서 호출하는 곳은 없다. */
    @Query(value = """
        SELECT DISTINCT e.fixture_id FROM player_match_event AS e
        WHERE player_id IN (:playerIdList)
        AND e.fixture_id IS NOT NULL
    """,
    nativeQuery = true)
    List<Long> fixtureIdList(List<Long> playerIdList);

    /** 여러 경기의 활성 이벤트를 수신 순서로 읽는다. 현재 운영 코드와 테스트에서 호출하는 곳은 없다. */
    @Query(value = """
        SELECT e.* FROM player_match_event AS e
        WHERE e.fixture_id IN (:fixtureIdList)
        AND NOT EXISTS(SELECT 1 FROM player_match_event AS s
                       WHERE s.supersedes_event_id = e.id)
        ORDER BY e.received_at, e.id
    """,
    nativeQuery = true)
    List<PlayerMatchEvent> findActiveEventsByFixtureIdIn(List<Long> fixtureIdList);

    /** 여러 선수의 활성 뉴스(경기 없는 이벤트)를 수신 순서로 읽는다. 현재 운영 코드와 테스트에서 호출하는 곳은 없다. */
    @Query(value = """
        SELECT e.* FROM player_match_event AS e
        WHERE e.player_id IN (:playerIdList)
        AND e.fixture_id IS NULL
        AND NOT EXISTS(SELECT 1 FROM player_match_event AS s
                       WHERE s.supersedes_event_id = e.id)
        ORDER BY e.received_at, e.id
    """,
    nativeQuery = true)
    List<PlayerMatchEvent> findActiveNewsByPlayerIdIn(List<Long> playerIdList);

    /**
     * E[s] fold에 쓸 supersede 체인 말단 뉴스의 값 객체 투영이다.
     * <p>
     * 부상·출전 정지·복귀 뉴스만 선수·수신 순서로 읽는다.
     * <b>호출하는 곳</b> — {@code BotContextFactory}(봇 기대치 E[s] 계산).
     */
    @Query(value = """
        SELECT e.id AS eventId,
               e.player_id AS playerId,
               e.event_type AS eventType,
               DATE_FORMAT(e.received_at, '%Y-%m-%dT%H:%i:%s.%fZ') AS receivedAt
        FROM player_match_event AS e
        WHERE e.player_id IN (:playerIdList)
          AND e.fixture_id IS NULL
          AND e.event_type IN ('INJURY', 'SUSPENSION', 'RETURN')
          AND NOT EXISTS(SELECT 1 FROM player_match_event AS s
                         WHERE s.supersedes_event_id = e.id)
        ORDER BY e.player_id, e.received_at, e.id
    """,
    nativeQuery = true)
    List<ExpectationNewsHistory> findActiveExpectationNewsHistoryByPlayerIdIn(List<Long> playerIdList);

    /** {@link PlayerMatchEventRepository#findActiveExpectationNewsHistoryByPlayerIdIn}의 한 행. {@code eventType}은 {@code INJURY}·{@code SUSPENSION}·{@code RETURN} 중 하나의 이름이다. */
    interface ExpectationNewsHistory {
        Long getEventId();

        Long getPlayerId();

        String getEventType();

        Instant getReceivedAt();
    }
}
