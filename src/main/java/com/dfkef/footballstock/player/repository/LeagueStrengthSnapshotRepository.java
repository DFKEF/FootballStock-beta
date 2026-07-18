package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.LeagueStrengthSnapshot;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LeagueStrengthSnapshotRepository extends JpaRepository<LeagueStrengthSnapshot, Long> {

    /** 상장 계산이 계수를 읽는 유일한 통로 — 외부 API가 아니라 동결 스냅샷만 사용한다 (D41). */
    Optional<LeagueStrengthSnapshot> findByBaseYearAndAssociationName(int baseYear, String associationName);

    /** 동기화 전 "이 연도 스냅샷이 이미 있는가" 판정 — 있으면 재조회·덮어쓰기 금지 (D41 불변). */
    boolean existsByBaseYear(int baseYear);
}
