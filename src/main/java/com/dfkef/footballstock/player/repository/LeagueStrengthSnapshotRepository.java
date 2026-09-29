package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** 최신 업로드 묶음과 그 안의 대회별 리그 강도를 조회한다. */
public interface LeagueStrengthSnapshotRepository
        extends JpaRepository<LeagueStrengthSnapshot, Long> {

    @Query("select max(s.sourceAsOfDate) from LeagueStrengthSnapshot s where s.source = :source")
    Optional<LocalDate> findLatestSourceAsOfDate(@Param("source") String source);

    long countBySourceAndSourceAsOfDate(String source, LocalDate sourceAsOfDate);

    Optional<LeagueStrengthSnapshot> findBySourceAndSourceAsOfDateAndLeagueId(
            String source,
            LocalDate sourceAsOfDate,
            long leagueId
    );

    List<LeagueStrengthSnapshot> findAllBySourceAndSourceAsOfDate(
            String source,
            LocalDate sourceAsOfDate
    );

    /**
     * 그 리그의 강도 스냅샷이 하나라도 있는지 확인한다(소스·기준일과 무관).
     * <p>
     * <b>호출하는 곳</b> — {@code CompetitionCatalogSync.sync}. 이미 강도를 만든 리그는 CSV에서 빠져도 대회·분류 행을 지우지 않는다.
     *
     * @param leagueId API-Football {@code league.id}
     * @return 스냅샷이 하나라도 있으면 {@code true}
     */
    boolean existsByLeagueId(long leagueId);
}
