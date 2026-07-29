package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Es0SeasonInputSnapshot;
import com.dfkef.footballstock.player.domain.Es0SeasonInputId;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 상장 산정 입력 영수증 저장 (D46) — 쓰기 전용에 가깝다.
 * <p>
 * 상장 트랜잭션이 시즌당 한 행 저장하고, 그 뒤로 어떤 계산도 읽지 않는다.
 * 사람이 "이 선수 기준선이 왜 이 값이었나"를 물을 때만 조회하므로 커스텀 메서드를
 * 미리 만들지 않는다 — 조회 화면이 실제로 생기면 그때 추가한다.
 */
public interface Es0SeasonInputSnapshotRepository
        extends JpaRepository<Es0SeasonInputSnapshot, Es0SeasonInputId> {
}
