package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * 상장 계산이 리그 강도를 읽는 유일한 통로 (D41).
 * <p>
 * 반드시 <b>묶음 먼저, 리그 나중</b> 순서로 쓴다.
 * <ol>
 *   <li>{@link #findLatestSourceAsOfDate}로 그 소스의 가장 최신 묶음 날짜를 구한다</li>
 *   <li>{@link #findBySourceAndSourceAsOfDateAndLeagueId}로 그 묶음 안에서 리그를 찾는다</li>
 *   <li>둘 중 어느 단계든 비면 상장 계산을 실패시킨다 — 추측한 값으로 종목을 만들지 않는다</li>
 * </ol>
 * 2단계를 건너뛰고 리그별 최신 행을 바로 찾는 메서드는 두지 않는다. 그런 조회가
 * 있으면 새 묶음에서 빠진 리그가 옛 묶음 값으로 조용히 대체돼 3단계의 실패가
 * 일어나지 않는다.
 */
public interface LeagueStrengthSnapshotRepository extends JpaRepository<LeagueStrengthSnapshot, Long> {

    /**
     * 그 소스의 가장 최신 묶음 날짜. 행이 하나도 없으면 비어 있다.
     * <p>
     * 날짜만 돌려준다 — 행을 돌려주면 그 행의 값을 그대로 쓰고 싶어지는데,
     * 묶음 안에서 리그를 다시 찾는 2단계를 건너뛰게 되기 때문이다.
     */
    @Query("select max(s.sourceAsOfDate) from LeagueStrengthSnapshot s where s.source = :source")
    Optional<LocalDate> findLatestSourceAsOfDate(@Param("source") String source);

    /** 지정한 묶음 안에서 리그 하나를 찾는다. UNIQUE 제약이 있어 최대 한 건이다. */
    Optional<LeagueStrengthSnapshot> findBySourceAndSourceAsOfDateAndLeagueId(
            String source,
            LocalDate sourceAsOfDate,
            long leagueId
    );

    /** 같은 기준일을 다시 임포트할 때 이미 저장된 행을 건너뛰기 위한 조회. */
    List<LeagueStrengthSnapshot> findAllBySourceAndSourceAsOfDate(
            String source,
            LocalDate sourceAsOfDate
    );

    LocalDate source(String source);
}
