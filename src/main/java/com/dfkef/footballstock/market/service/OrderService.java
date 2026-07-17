package com.dfkef.footballstock.market.service;

import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * ★★★ 프로젝트의 심장 — 본인 구현 (§11 AI 협업 경계).
 * 접수와 매칭은 하나의 트랜잭션 (D21) — 분리하면 가격-시간 우선이 깨진다.
 * 봇(BotEngine)도 정확히 이 서비스를 호출한다 — 봇 전용 경로 금지 (D9).
 */
@Service
@RequiredArgsConstructor
public class OrderService {

    private final PlayerRepository playerRepository;
    private final OrderRepository orderRepository;
    private final WalletRepository walletRepository;
    private final MatchingEngine matchingEngine;
    private final OrderValidator orderValidator;
    private final Clock clock;
    // TODO Week 2: HoldingRepository, MarketConfigService(수수료율), LedgerService 주입

    /**
     * ★ §6.2 접수+체결 단일 트랜잭션 — 이 주석이 곧 명세:
     *
     *   @Transactional
     *   1. player 행 FOR UPDATE                       ← 종목 직렬화 (D21/D39)
     *   2. 검증: 가격 밴드 ±30%(기준가 = 직전 체결가 or 상장가), 자기교차, 수량
     *   3. 본인 wallet(BUY: 가격×수량×(1+수수료율) 예약) / holding(SELL: 수량 예약) 잠금
     *      — 부족 시 예외 → 롤백
     *   4. 주문 INSERT (status=NEW, feeRateSnapshotBp 스냅샷, createdAt은 clock)
     *   5. matchingEngine.match(...) — 체결 루프
     *   6. 잔량 있으면 그대로 호가장 대기
     *   커밋 후: WebSocket 발행은 afterCommit (트랜잭션 밖, Week 4)
     */
    public OrderResponse placeOrder(long memberId, OrderRequest request) {
        throw new UnsupportedOperationException("TODO Week 2 ★ 본인 구현 (§6.2)");
    }

    /**
     * ★ 취소 — 같은 player 락을 잡는다 (D21: 매칭 중 주문의 취소 경합 차단).
     *   player 락 → 주문 조회(본인 것·활성 상태 검증) → 잔량 CANCELLED → 예약 해제
     */
    public void cancelOrder(long memberId, long orderId) {
        throw new UnsupportedOperationException("TODO Week 2 ★ 본인 구현");
    }

    public List<OrderResponse> getMyOrders(long memberId) {
        // TODO Week 2 (조회는 락 불필요)
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
