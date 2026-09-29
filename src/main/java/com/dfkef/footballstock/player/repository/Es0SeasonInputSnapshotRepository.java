package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Es0SeasonInputSnapshot;
import com.dfkef.footballstock.player.domain.Es0SeasonInputId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 상장 산정 입력 영수증 저장 (D46) — 쓰기 전용에 가깝다.
 * <p>
 * 상장 트랜잭션이 시즌당 한 행 저장하고, 그 뒤로 어떤 계산도 읽지 않는다.
 * 사람이 "이 선수 기준선이 왜 이 값이었나"를 물을 때만 조회하므로 커스텀 메서드를
 * 미리 만들지 않는다 — 조회 화면이 실제로 생기면 그때 추가한다.
 * <p>
 * <b>호출하는 곳</b> — {@code ListingService.listPlayer}({@code saveAll}, {@code saveCompetition}).
 */
public interface Es0SeasonInputSnapshotRepository
        extends JpaRepository<Es0SeasonInputSnapshot, Es0SeasonInputId> {

    /**
     * 한 시즌 계산에 실제로 포함한 대회 하나를 {@code es0_season_competition}에 남긴다.
     * <p>
     * 이 표는 엔티티가 없어 네이티브 INSERT로 쓴다. 부모 영수증 행이 먼저 DB에 있어야 하므로
     * {@code flushAutomatically}로 앞선 {@code saveAll}을 먼저 내보낸다.
     * <b>호출하는 곳</b> — {@code ListingService.listPlayer}(영수증 저장 직후, 시즌·대회마다 한 번).
     *
     * @param playerId 상장한 선수 ID
     * @param seasonYear 시즌 연도
     * @param leagueId 포함한 대회의 API-Football {@code league.id}
     */
    @Modifying(flushAutomatically = true)
    @Query(value = "INSERT INTO es0_season_competition (player_id, season_year, league_id) "
            + "VALUES (:playerId, :seasonYear, :leagueId)", nativeQuery = true)
    void saveCompetition(@Param("playerId") long playerId,
                         @Param("seasonYear") int seasonYear,
                         @Param("leagueId") long leagueId);
}
