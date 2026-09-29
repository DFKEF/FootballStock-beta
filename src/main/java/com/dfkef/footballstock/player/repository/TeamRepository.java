package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Team;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 팀 카탈로그 조회 — PK가 API-Football {@code team.id}라 {@code findById}로 끝난다.
 * <p>
 * 상장 경로는 선수 통계에 등장한 팀마다 여기를 먼저 보고, 없을 때만
 * {@code ListingDataProvider.fetchTeam}으로 채운다. 커스텀 조회는 두지 않는다 —
 * 이름이나 국가로 팀을 찾을 소비자가 없다. (예외: 팀 로고 표시용 {@link #findAllByNameIn})
 * <p>
 * <b>호출하는 곳</b> — {@code ListingService}({@code findById}로 먼저 찾고, 없으면 provider 정보로 {@code save}),
 * {@code PlayerService.teamLogoUrlMap}(선수 응답의 팀 로고).
 */
public interface TeamRepository extends JpaRepository<Team, Long> {

    /**
     * 팀 이름이 정확히 같은 카탈로그 행을 한 번에 찾는다.
     * <p>
     * <b>호출하는 곳</b> — {@code PlayerService.teamLogoUrlMap}. 선수의 외부 팀 번호로 로고를 못 찾았을 때만 이름으로 한 번 더 찾는다.
     *
     * @param nameList 찾을 팀 이름 목록
     * @return 이름이 일치하는 팀. 같은 이름이 여럿이면 모두
     */
    List<Team> findAllByNameIn(Collection<String> nameList);
}
