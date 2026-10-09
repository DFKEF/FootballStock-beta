package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Competition;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * CSV 대회 카탈로그 저장소({@code league.id}가 ID).
 */
public interface CompetitionRepository extends JpaRepository<Competition, Long> {

    /** 상장·거래정지 선수의 현재 팀에 연결된 리그만 중복 없이 이름·번호순으로 조회한다. 호출: {@code PlayerService.getLeagues}. */
    @Query("""
            SELECT DISTINCT competition
            FROM Competition competition
            JOIN Team team ON team.currentLeagueId = competition.apiFootballLeagueId
            JOIN Player player ON player.externalTeamId = team.apiFootballTeamId
            ORDER BY competition.name ASC, competition.apiFootballLeagueId ASC
            """)
    List<Competition> findCurrentLeagues();
}
