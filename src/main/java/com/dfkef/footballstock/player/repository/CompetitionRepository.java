package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Competition;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * CSV 대회 카탈로그 저장소({@code league.id}가 ID).
 */
public interface CompetitionRepository extends JpaRepository<Competition, Long> {
}
