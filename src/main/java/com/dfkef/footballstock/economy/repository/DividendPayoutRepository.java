package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.DividendPayout;
import java.time.Instant;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DividendPayoutRepository extends JpaRepository<DividendPayout, Long> {

    boolean existsByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    /** E[s] fold에 쓸, 틱 시작 시각까지 정산된 선수별 경기 관측 이력을 읽는다. */
    @Query(value = """
            SELECT payout.id AS payoutId,
                   payout.player_id AS playerId,
                   payout.stat_score_milli AS statScoreMilli,
                   fixture.kickoff_at AS kickoffAt,
                   CASE stat.team_side
                       WHEN 'HOME' THEN fixture.home_difficulty_weight_milli
                       WHEN 'AWAY' THEN fixture.away_difficulty_weight_milli
                   END AS difficultyWeightMilli
            FROM dividend_payout AS payout
            JOIN fixture ON fixture.id = payout.fixture_id
            JOIN player_match_stat AS stat
                ON stat.fixture_id = payout.fixture_id
               AND stat.player_id = payout.player_id
            WHERE payout.player_id IN (:playerIdList)
              AND payout.settled_at IS NOT NULL
              AND payout.settled_at <= :now
            ORDER BY payout.player_id, fixture.kickoff_at, payout.id
            """, nativeQuery = true)
    List<SettledExpectationHistory> findSettledExpectationHistoryByPlayerIdIn(
            List<Long> playerIdList,
            Instant now
    );

    /** 선수 상세 화면에 표시할 경기별 확정 배당 이력을 최신 경기부터 조회한다. */
    @Query(value = """
            SELECT payout.fixture_id AS fixtureId,
                   fixture.competition AS competition,
                   fixture.home_team AS homeTeam,
                   fixture.away_team AS awayTeam,
                   fixture.kickoff_at AS kickoffAt,
                   payout.stat_score_milli AS statScoreMilli,
                   payout.per_share_amount AS perShareAmountUnit,
                   payout.settled_at AS settledAt
            FROM dividend_payout AS payout
            JOIN fixture ON fixture.id = payout.fixture_id
            WHERE payout.player_id = :playerId
              AND payout.settled_at IS NOT NULL
            ORDER BY fixture.kickoff_at DESC, payout.fixture_id DESC
            """, nativeQuery = true)
    List<PlayerDividendHistory> findPlayerDividendHistory(@Param("playerId") Long playerId);

    interface SettledExpectationHistory {
        Long getPayoutId();

        Long getPlayerId();

        Long getStatScoreMilli();

        Instant getKickoffAt();

        Long getDifficultyWeightMilli();
    }

    interface PlayerDividendHistory {
        Long getFixtureId();

        String getCompetition();

        String getHomeTeam();

        String getAwayTeam();

        Instant getKickoffAt();

        Long getStatScoreMilli();

        Long getPerShareAmountUnit();

        Instant getSettledAt();
    }
}
