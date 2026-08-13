package com.dfkef.footballstock.player.repository;

import com.dfkef.footballstock.player.domain.Player;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface PlayerRepository extends JpaRepository<Player, Long> {

    /**
     * 종목 직렬화 락 (D21/D39).
     * <p>
     * 접수+매칭, 취소, 배당 FT 스냅샷은 전부 트랜잭션 시작 시 이 메서드로
     * player 행을 잠근 뒤 진행한다 (§6.1).
     *
     * @param id 잠글 선수 ID
     * @return 잠긴 선수, 없으면 빈 값
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Player> findWithLockById(Long id);

    Optional<Player> findByExternalPlayerId(Long externalPlayerId);

    /** 경기 한 건의 스탯 라인 전원을 한 번에 상장 종목으로 옮길 때 쓴다 — 선수당 1콜을 막는다. */
    List<Player> findByExternalPlayerIdIn(Collection<Long> externalPlayerIdList);
}
