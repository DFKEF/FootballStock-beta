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
import org.springframework.transaction.annotation.Transactional;

/**
 * 주문 접수·체결·취소 — 4단계 거래 경로의 조립 서비스 (§11 AI 협업 경계).
 * <p>
 * 접수와 매칭은 하나의 트랜잭션이다 (D21) — 분리하면 가격-시간 우선이 깨진다.
 * 봇({@code BotEngine})도 정확히 이 서비스를 호출한다 — 봇 전용 경로는 만들지 않는다 (D9).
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
    // TODO 4단계: HoldingRepository, MarketConfigService(수수료율), AccountTransactionService 주입

    /**
     * 지정가 주문을 접수하고 즉시 매칭을 시도한다.
     * <p>
     * §6.2 접수+체결 단일 트랜잭션 절차 — 아래 순서가 곧 명세다:
     * <ol>
     *   <li>{@code @Transactional}
     *   <li>player 행 {@code FOR UPDATE} — 종목 직렬화 (D21/D39)
     *   <li>검증: 가격 밴드 ±30%(기준가 = 직전 체결가 또는 상장가), 자기교차, 수량
     *   <li>본인 wallet(BUY: 가격×수량×(1+수수료율) 예약) / holding(SELL: 수량 예약) 잠금
     *       — 부족하면 예외를 던져 롤백
     *   <li>주문 INSERT ({@code status=NEW}, {@code feeRateSnapshotBp} 스냅샷,
     *       {@code createdAt}은 주입된 {@link Clock} 경유)
     *   <li>{@link MatchingEngine#match}로 체결 루프 실행
     *   <li>잔량이 남으면 그대로 호가장에 대기
     * </ol>
     * 커밋 후 WebSocket 발행은 {@code afterCommit}(트랜잭션 밖, Week 4)에서 처리한다.
     *
     * @param memberId 주문자 회원 ID
     * @param request  종목·방향·가격·수량
     * @return 접수 결과(주문 ID·체결 상태)
     */
    @Transactional
    public OrderResponse placeOrder(long memberId, OrderRequest request) {
        throw new UnsupportedOperationException("TODO 4단계 (§6.2)");
    }

    /**
     * 주문을 취소한다.
     * <p>
     * 체결과 같은 player 락을 잡는다 (D21 — 매칭 중인 주문의 취소 경합을 차단).
     * 순서: player 락 → 주문 조회(본인 것·활성 상태 검증) → 잔량을 CANCELLED로 → 예약 해제.
     *
     * @param memberId 취소를 요청한 회원 ID (본인 주문인지 검증에 사용)
     * @param orderId  취소할 주문 ID
     */
    public void cancelOrder(long memberId, long orderId) {
        throw new UnsupportedOperationException("TODO 4단계");
    }

    /**
     * 내 주문 목록을 조회한다. 조회 전용이라 락이 불필요하다.
     *
     * @param memberId 조회할 회원 ID
     * @return 해당 회원의 주문 목록
     */
    public List<OrderResponse> getMyOrders(long memberId) {
        throw new UnsupportedOperationException("TODO 4단계");
    }
}
