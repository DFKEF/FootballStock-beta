package com.dfkef.footballstock.market.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.Order;
import com.dfkef.footballstock.market.domain.OrderSide;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * {@link MatchingEngine} — 체결 루프 (§6.2 LOOP, §4.2 체결 규칙, D21 우선순위 키).
 * <p>
 * <b>픽스처 제약:</b> {@code Order}·{@code Trade}는 protected 기본 생성자만 있고
 * 팩토리·세터가 없어 실체를 만들 수 없다. 주문 픽스처는 Mockito mock으로 getter만
 * 스텁했다. 또 반대편 최우선 호가를 가져오는 리포지토리 메서드
 * ({@code findBestCounterOrderForUpdate} — OrderRepository에 주석 TODO로만 존재)가
 * 아직 없어서, 호가장에 반대 주문을 "깔아두는" 스텁 자체가 불가능하다.
 * 그래서 지금 표현 가능한 것은 "빈 호가장" 케이스뿐이다.
 *
 * <h2>시그니처 확정 후 추가할 케이스 (반대편 호가 조회 메서드가 생기면)</h2>
 * 전부 손계산 오라클을 미리 적어둔다. 반대편 호가 스텁이 가능해지는 즉시 테스트로 승격할 것.
 * <ol>
 *   <li><b>체결가는 항상 maker 가격 (§4.2):</b> 매도 5,000pt 10주 대기 중 +
 *       매수 5,030pt 10주 진입 → 체결 1건, 가격 5,000pt(maker), 수량 10주.
 *       incoming(taker) 가격 5,030pt로 체결되면 안 된다.</li>
 *   <li><b>가격 우선:</b> 매도 5,000pt·5,020pt 대기 + 매수 5,030pt 진입 →
 *       5,000pt부터 체결 (매수는 낮은 매도호가부터). 반대로 매수 5,030·5,010 대기 +
 *       매도 5,000 진입 → 5,030pt부터 (매도는 높은 매수호가부터).</li>
 *   <li><b>시간 우선:</b> 같은 5,000pt 매도가 createdAt 10:00:00 / 10:00:01 두 건이면
 *       먼저 접수된 쪽부터.</li>
 *   <li><b>id tie-break (D21):</b> price·createdAt까지 같으면 id 작은 쪽부터 —
 *       (price, created_at, id) 3중 키.</li>
 *   <li><b>부분 체결과 잔량:</b> 매도 5,000pt 4주 대기 + 매수 5,030pt 10주 진입 →
 *       체결 4주(min(10, 4)), 매도 주문 FILLED(잔량 0), 매수 주문 잔량 6주로
 *       PARTIALLY_FILLED, 다음 최우선 호가로 루프 계속.</li>
 *   <li><b>교차하지 않으면 체결 없음:</b> 매도 최저가 5,100pt 대기 + 매수 5,030pt 진입 →
 *       5,030 &lt; 5,100 이므로 체결 0건, incoming은 잔량 그대로 호가장 대기.</li>
 *   <li><b>여러 건 연쇄 체결:</b> 매도 5,000pt 3주·5,010pt 3주 대기 + 매수 5,030pt 10주 →
 *       체결 2건(3주@5,000 + 3주@5,010), 잔량 4주 대기. 체결마다
 *       {@code tradeSettler.settle(...)} 호출 verify.</li>
 * </ol>
 * 체결 상태 갱신(remaining 감소, FILLED 전이)은 {@code Order}에 상태 변경 메서드가
 * 생겨야 mock verify 또는 실체 픽스처로 단언할 수 있다 — 현재는 공백.
 */
@Disabled("4단계: 가격-시간 우선 매칭 엔진 구현 후 활성화")
class MatchingEngineTest {

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final TradeSettler tradeSettler = mock(TradeSettler.class);
    private final MatchingEngine engine = new MatchingEngine(orderRepository, tradeRepository, tradeSettler);

    @Test
    @Disabled("반대 주문 조회 API와 실제 체결 결과 테스트를 추가한 뒤 활성화")
    @DisplayName("빈 호가장: 반대편 호가가 없으면 체결 0건 — 정산·체결 저장이 일어나지 않는다")
    void emptyBookProducesNoTrades() {
        // given — 매수 주문 하나만 진입, 반대편(SELL) 호가는 아무것도 없음.
        // 반대편 조회 쿼리 메서드가 아직 미확정이라 명시 스텁 대신 Mockito 기본값
        // (빈 Optional/빈 List)에 의존한다. 쿼리 메서드 확정 후 명시 스텁으로 교체할 것.
        Member buyer = mock(Member.class);
        when(buyer.getId()).thenReturn(10L);
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(1L);

        Order incoming = mock(Order.class);
        when(incoming.getId()).thenReturn(7L);
        when(incoming.getMember()).thenReturn(buyer);
        when(incoming.getPlayer()).thenReturn(player);
        when(incoming.getSide()).thenReturn(OrderSide.BUY);
        when(incoming.getPrice()).thenReturn(5_030L);
        when(incoming.getQuantity()).thenReturn(10L);
        when(incoming.getRemainingQuantity()).thenReturn(10L);

        // when
        List<Trade> trades = engine.match(incoming);

        // then — §6.2: best 없음 → 즉시 BREAK. 체결·정산 어느 쪽도 일어나면 안 된다.
        assertNotNull(trades);
        assertTrue(trades.isEmpty());
        verify(tradeSettler, never()).settle(any(), any(), anyLong(), anyLong());
        verify(tradeRepository, never()).save(any());
    }
}
