package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Trade;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TradeRepository extends JpaRepository<Trade, Long> {

    /**
     * 최근 체결가 — 밴드 기준가(D16), 시가평가, 시총 표시에 쓴다.
     * 체결 이력이 없으면 호출부에서 상장가로 폴백해야 한다.
     *
     * @param playerId 조회할 선수 ID
     * @return 가장 최근 체결, 없으면 빈 값
     */
    Optional<Trade> findTopByPlayerIdOrderByIdDesc(Long playerId);

    List<Trade> findTop50ByPlayerIdOrderByIdDesc(Long playerId);

    /**
     * 캔들 재집계 구간의 체결을 실제 체결 시각과 ID 순서로 반환한다.
     *
     * @param from 포함할 시작 시각
     * @param to 제외할 종료 시각
     * @return 구간 안의 체결 목록
     */
    List<Trade> findByExecutedAtGreaterThanEqualAndExecutedAtLessThanOrderByExecutedAtAscIdAsc(
            Instant from,
            Instant to);

    @Query(value = """
        SELECT t.* FROM trade AS t
        WHERE t.player_id IN (:playerIdList)
        AND t.id = (
            SELECT MAX(m.id)  FROM trade AS m
            WHERE t.player_id = m.player_id
        )
    """,
    nativeQuery = true)
    List<Trade> findLatestByPlayerIdIn(List<Long> playerIdList);
}
