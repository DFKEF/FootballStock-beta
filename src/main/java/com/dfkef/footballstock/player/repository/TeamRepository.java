package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Team;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 팀 카탈로그 조회 — PK가 API-Football {@code team.id}라 {@code findById}로 끝난다.
 * <p>
 * 상장 경로는 선수 통계에 등장한 팀마다 여기를 먼저 보고, 없을 때만
 * {@code ListingDataProvider.fetchTeam}으로 채운다. 커스텀 조회는 두지 않는다 —
 * 이름이나 국가로 팀을 찾을 소비자가 없다.
 */
public interface TeamRepository extends JpaRepository<Team, Long> {
}
