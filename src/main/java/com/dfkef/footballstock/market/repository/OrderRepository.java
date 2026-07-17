package com.dfkef.footballstock.market.repository;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderRepository extends JpaRepository<Order, Long> {

    List<Order> findByMemberIdOrderByCreatedAtDesc(Long memberId);

    // ★ TODO Week 2 (본인 구현) — 매칭 루프의 심장 쿼리:
    //   반대편 최우선 호가 1건을 FOR UPDATE로 가져온다.
    //   - 네이티브 쿼리: WHERE player_id=? AND side=? AND is_open=1 [AND 가격 조건]
    //     ORDER BY price [BUY 상대면 DESC], created_at, id  LIMIT 1  FOR UPDATE
    //   - 인덱스 (player_id, side, is_open, price, created_at, id)를 타는지 EXPLAIN 확인 (§5)
    // Optional<Order> findBestCounterOrderForUpdate(Long playerId, OrderSide counterSide, long limitPrice);

    // TODO Week 2: 호가창 스냅샷 — (price별 SUM(remaining)) 상위 N (§9.1 orderbook)
}
