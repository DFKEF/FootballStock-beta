package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Competition;
import org.springframework.data.jpa.repository.JpaRepository;

/** API-Football 대회 카탈로그 저장소. */
public interface CompetitionRepository extends JpaRepository<Competition, Long> {
}
