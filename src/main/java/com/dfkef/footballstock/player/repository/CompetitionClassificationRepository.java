package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.CompetitionClassification;
import org.springframework.data.jpa.repository.JpaRepository;

/** 지원 대회의 내부 유형 분류 저장소. */
public interface CompetitionClassificationRepository
        extends JpaRepository<CompetitionClassification, Long> {
}
