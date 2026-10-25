package com.dfkef.footballstock.economy.repository;

import com.dfkef.footballstock.economy.domain.DividendPayout;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 경기·선수별 가계산·확정 결과와 완료된 기대치 갱신용 이력을 조회하는 저장소. */
public interface DividendPayoutRepository extends JpaRepository<DividendPayout, Long> {

    /**
     * 한 경기·선수의 배당 결과가 이미 생성됐는지 확인한다.
     * <p>
     * 행 존재만 확인한다. 지급 완료 여부는 경기 잠금 안에서 {@code settledAt}으로 확인한다.
     *
     * @param fixtureId 내부 경기 ID
     * @param playerId 내부 선수 ID
     * @return 이미 배당 결과가 있으면 {@code true}
     */
    boolean existsByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    /**
     * 경기·선수별 배당 결과 한 건을 조회한다. 기록이 없으면 빈 Optional을 반환한다.
     * <p>호출: {@code DividendService}의 {@code isPlayerSettled}, {@code saveProvisionalDividend}, {@code settle}.
     */
    Optional<DividendPayout> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    /** 해당 경기의 선수별 배당 결과 목록을 조회한다. 호출: {@code DividendService.getFixtureDividends}. */
    List<DividendPayout> findByFixtureId(Long fixtureId);

    /**
     * VALUE 봇의 E[s] 계산에 쓸 정산 경기 관측 이력을 선수·경기 시간 순으로 읽는다.
     * <p>
     * <b>호출하는 곳</b> — {@code BotContextFactory}(틱 시작 스냅샷). 결과를 순서대로 접어(fold) 선수별 기대치를 만든다.
     * <br>{@code CASE stat.team_side}로 그 선수 팀 쪽의 난이도 w만 고른다 — 한 경기에 홈·원정 w가 둘 다 있기 때문이다.
     * 정렬은 (선수, 킥오프, 배당 ID) — EWMA는 순서가 결과를 바꾸므로 정산 순서가 아니라 경기 순서로 고정한다.
     *
     * @param playerIdList 기대치를 계산할 내부 선수 ID 목록
     * @param now 이 시각까지 정산된 배당만 포함하는 틱 기준 시각
     * @return 선수별 스탯 점수와 난이도 가중치 이력
     */
    @Query(value = """
            SELECT payout.id AS payoutId,
                   payout.player_id AS playerId,
                   payout.stat_score_milli AS statScoreMilli,
                   DATE_FORMAT(fixture.kickoff_at, '%Y-%m-%dT%H:%i:%s.%fZ') AS kickoffAt,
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

    /**
     * 선수 상세 화면의 가계산·보류·취소·확정 배당 이력을 최신 경기부터 조회한다.
     * UTC DATETIME은 ISO 문자열로 반환해 native projection의 JDBC 기본 시간대 변환을 피한다.
     * <p>
     * <b>호출하는 곳</b> — {@code PlayerService}(선수 상세·기간별 배당 조회).
     *
     * @param playerId 조회할 내부 선수 ID
     * @return 대회·상대 팀·스탯 점수·주당 배당을 포함한 경기별 이력
     */
    @Query(value = """
            SELECT payout.fixture_id AS fixtureId,
                   fixture.competition AS competition,
                   fixture.home_team AS homeTeam,
                   fixture.away_team AS awayTeam,
                   DATE_FORMAT(fixture.kickoff_at, '%Y-%m-%dT%H:%i:%s.%fZ') AS kickoffAt,
                   fixture.status AS fixtureStatus,
                   payout.stat_score_milli AS statScoreMilli,
                   payout.per_share_amount AS perShareAmountUnit,
                   DATE_FORMAT(payout.settled_at, '%Y-%m-%dT%H:%i:%s.%fZ') AS settledAt,
                   stat.minutes AS minutes,
                   stat.goals AS goals,
                   stat.assists AS assists,
                   stat.red_cards AS redCards,
                   stat.rating_milli AS ratingMilli
            FROM dividend_payout AS payout
            JOIN fixture ON fixture.id = payout.fixture_id
            LEFT JOIN player_match_stat AS stat
                ON stat.fixture_id = payout.fixture_id
               AND stat.player_id = payout.player_id
            WHERE payout.player_id = :playerId
            ORDER BY fixture.kickoff_at DESC, payout.fixture_id DESC
            """, nativeQuery = true)
    List<PlayerDividendHistory> findPlayerDividendHistory(@Param("playerId") Long playerId);

    /** VALUE 봇 기대치 계산에 필요한 정산 경기 한 건. */
    interface SettledExpectationHistory {
        /**
         * 배당 결과 행의 ID를 반환한다.
         *
         * @return 배당 결과 ID
         */
        Long getPayoutId();

        /**
         * 관측 대상 선수의 내부 ID를 반환한다.
         *
         * @return 내부 선수 ID
         */
        Long getPlayerId();

        /**
         * 정산에 사용한 경기 스탯 점수를 반환한다.
         *
         * @return 경기 스탯 점수 × 1,000
         */
        Long getStatScoreMilli();

        /**
         * 관측 순서를 정할 경기 킥오프 시각을 반환한다.
         *
         * @return 경기 킥오프 시각
         */
        Instant getKickoffAt();

        /**
         * 해당 선수 팀 관점의 경기 난이도 가중치를 반환한다.
         *
         * @return 경기 난이도 가중치 × 1,000
         */
        Long getDifficultyWeightMilli();
    }

    /** 선수 상세 화면의 경기별 배당 이력 한 행. */
    interface PlayerDividendHistory {
        /** 경기·정산 상태의 enum 이름을 반환한다. */
        String getFixtureStatus();

        /**
         * 배당 결과에 연결된 내부 경기 ID를 반환한다.
         *
         * @return 내부 경기 ID
         */
        Long getFixtureId();

        /**
         * 화면에 표시할 대회 이름을 반환한다.
         *
         * @return 대회 이름
         */
        String getCompetition();

        /**
         * 화면에 표시할 홈팀 이름을 반환한다.
         *
         * @return 홈팀 이름
         */
        String getHomeTeam();

        /**
         * 화면에 표시할 원정팀 이름을 반환한다.
         *
         * @return 원정팀 이름
         */
        String getAwayTeam();

        /**
         * 화면에 표시할 경기 킥오프 시각을 반환한다.
         *
         * @return 경기 킥오프 시각
         */
        Instant getKickoffAt();

        /**
         * 정산에 사용한 스탯 점수를 반환한다.
         *
         * @return 스탯 점수 × 1,000
         */
        Long getStatScoreMilli();

        /**
         * 해당 경기의 저장된 가계산 또는 확정 주당 배당을 반환한다.
         *
         * @return 주당 배당(unit)
         */
        Long getPerShareAmountUnit();

        /**
         * 실제 배당 지급을 완료한 시각을 반환한다.
         *
         * @return 배당 정산 시각(UTC). 미정산이면 null
         */
        Instant getSettledAt();

        /** 출전 시간(분). 스탯이 없는 경기에는 null을 반환한다. */
        Integer getMinutes();

        /** 득점 수. 스탯이 없는 경기에는 null을 반환한다. */
        Integer getGoals();

        /** 도움 수. 스탯이 없는 경기에는 null을 반환한다. */
        Integer getAssists();

        /** 퇴장 수. 스탯이 없는 경기에는 null을 반환한다. */
        Integer getRedCards();

        /** 경기 평점 × 1,000. 스탯이 없는 경기에는 null을 반환하며 실제 0점은 유지한다. */
        Integer getRatingMilli();
    }
}
