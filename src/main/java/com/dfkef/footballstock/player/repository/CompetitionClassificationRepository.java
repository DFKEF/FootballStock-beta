package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.CompetitionClassification;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * CSV가 관리하는 대회의 내부 유형 분류 저장소({@code league.id}가 ID).
 * <p>
 * <b>호출하는 곳</b> — {@code ListingService}({@code findAll}: 호출별 계산 범위 고정, 미분류 대회는 제외·경고),
 * {@code APIbasedSyncService}({@code findAll}: 지원 대회 목록).
 */
public interface CompetitionClassificationRepository
        extends JpaRepository<CompetitionClassification, Long> {
}
