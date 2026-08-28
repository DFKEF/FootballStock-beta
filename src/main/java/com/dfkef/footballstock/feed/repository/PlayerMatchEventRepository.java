package com.dfkef.footballstock.feed.repository;

import com.dfkef.footballstock.feed.domain.PlayerMatchEvent;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PlayerMatchEventRepository extends JpaRepository<PlayerMatchEvent, Long> {

    boolean existsByProviderAndExternalEventId(String provider, String externalEventId);

    Optional<PlayerMatchEvent> findByProviderAndExternalEventId(String provider, String externalEventId);

    List<PlayerMatchEvent> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    // FT 배당 스냅샷 대상. player가 null인 미상장 선수 이벤트는 내부 조인이 걸러낸다 (D48).
    // 선수 락 순서를 고정하려면 오름차순이어야 한다 (데드락 방지).
    @Query("""
                SELECT DISTINCT e.player.id FROM PlayerMatchEvent e
                WHERE e.fixture.id = :fixtureId
                ORDER BY e.player.id
            """)
    List<Long> findListedPlayerIdsByFixtureId(Long fixtureId);

    // 봇 / 타임라인 용도. 배당은 player_match_stat을 읽는다.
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

    @Query(value = """
        SELECT DISTINCT e.fixture_id FROM player_match_event AS e
        WHERE player_id IN (:playerIdList)
        AND e.fixture_id IS NOT NULL
    """,
    nativeQuery = true)
    List<Long> fixtureIdList(List<Long> playerIdList);

    @Query(value = """
        SELECT e.* FROM player_match_event AS e
        WHERE e.fixture_id IN (:fixtureIdList)
        AND NOT EXISTS(SELECT 1 FROM player_match_event AS s
                       WHERE s.supersedes_event_id = e.id)
        ORDER BY e.received_at, e.id
    """,
    nativeQuery = true)
    List<PlayerMatchEvent> findActiveEventsByFixtureIdIn(List<Long> fixtureIdList);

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

    /** E[s] fold에 쓸 supersede 체인 말단 뉴스의 값 객체 투영이다. */
    @Query(value = """
        SELECT e.id AS eventId,
               e.player_id AS playerId,
               e.event_type AS eventType,
               e.received_at AS receivedAt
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

    interface ExpectationNewsHistory {
        Long getEventId();

        Long getPlayerId();

        String getEventType();

        Instant getReceivedAt();
    }
}
