package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.feed.domain.FixtureStatus;
import com.dfkef.footballstock.player.domain.PlayerMatchStat;
import com.dfkef.footballstock.player.domain.PlayerMatchStatId;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * 경기별 선수 스탯 라인 저장소.
 * <p>
 * <b>호출하는 곳</b> — 저장은 {@code StatIngestService}({@code saveAll}), 누락 선수 보완의 스탯 존재 확인은
 * {@code FixtureSettlementService}({@code existsById}), 배당 계산은 {@code DividendService},
 * Value 전망 관측은 {@code ValueTradingCycleService}.
 */
public interface PlayerMatchStatRepository extends JpaRepository<PlayerMatchStat, PlayerMatchStatId> {

    /** 배당 정산이 S의 입력을 읽는 통로 — {@code DividendService.settle}이 이 행 하나만 본다. */
    Optional<PlayerMatchStat> findByFixtureIdAndPlayerId(Long fixtureId, Long playerId);

    /** 관리자 배당 미리보기의 명단 선수 스탯을 한 쿼리로 읽는다. 호출: {@code DividendService.getFixtureDividendPreview}. */
    List<PlayerMatchStat> findByFixtureIdAndPlayerIdIn(Long fixtureId, Collection<Long> playerIds);

    /**
     * 선수들의 FT 최종 스탯 라인을 경기 킥오프 시각과 함께 읽는다 — Value 전망 관측 입력.
     * <p>
     * {@code (fixtureId, playerId)}당 한 행이며 정정은 같은 행을 덮으므로, 읽을 때마다 최신 최종본이다.
     * 지정한 경기 상태의 행만 읽는다. 행이 없는 경기(자료 미수집·스탯 실패)는 관측에 들어가지 않는다.
     *
     * @param playerIdList 선수 ID 목록
     * @param fixtureStatusList 포함할 경기 상태
     * @return 선수별 경기 관측
     */
    @Query("""
            select stat.playerId as playerId, stat.fixtureId as fixtureId, fixture.kickoffAt as kickoffAt,
                   stat.minutes as minutes, stat.goals as goals, stat.assists as assists,
                   stat.ratingMilli as ratingMilli, stat.redCards as redCards
            from PlayerMatchStat stat, Fixture fixture
            where fixture.id = stat.fixtureId
              and stat.playerId in :playerIdList
              and fixture.status in :fixtureStatusList
            """)
    List<ForecastObservationRow> findForecastObservations(
            Collection<Long> playerIdList, Collection<FixtureStatus> fixtureStatusList);

    /** {@link #findForecastObservations}의 결과 행. */
    interface ForecastObservationRow {
        Long getPlayerId();

        Long getFixtureId();

        Instant getKickoffAt();

        Integer getMinutes();

        Integer getGoals();

        Integer getAssists();

        Integer getRatingMilli();

        Integer getRedCards();
    }
}
