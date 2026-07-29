package com.dfkef.footballstock.market.service;

import org.junit.jupiter.api.Disabled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.dto.HoldingResponse;
import com.dfkef.footballstock.market.dto.TradeResponse;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.OrderRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * {@link MarketQueryService} — 호가창·체결·보유 조회 (§9.1).
 * <p>
 * <b>픽스처 제약:</b> 엔티티는 mock(getter 스텁)이다.
 *
 * <h2>시그니처·DTO 확정 후 추가할 케이스</h2>
 * <ol>
 *   <li><b>getOrderbook — 가격별 잔량 집계 상위 N (§9.1):</b> 집계 리포지토리 메서드가
 *       아직 없다(OrderRepository TODO "price별 SUM(remaining) 상위 N"). 메서드 확정 후
 *       손계산 예시로 검증할 것:
 *       살아있는 매수 주문이 1,000pt 잔량 3주 / 1,000pt 잔량 2주 / 990pt 잔량 7주면
 *       bids = [(1,000pt, 5주), (990pt, 7주)] — 같은 가격은 합산, 매수는 높은 가격부터.
 *       asks는 낮은 가격부터. FILLED/CANCELLED 주문과 잔량 0은 집계에서 제외.
 *       상위 N 경계(§9.2 WebSocket은 상위 5호가): 6개 가격이 있으면 5개만.</li>
 *   <li><b>보유 평단(총 매수 원가 ÷ 수량):</b> DOMAIN-MODEL-MAP §2 D — 평단은 저장하지
 *       않고 조회 시 totalCost ÷ quantity로 계산한다. 그런데 현재 HoldingResponse에는
 *       평단·totalCost 필드가 없어 표현 자리가 없다. 필드 추가 후:
 *       totalCost 75,000,000 unit ÷ 15주 = 5,000,000 unit/주 = 5,000pt/주.</li>
 *   <li><b>보유 종목 이름(playerName):</b> 이 서비스에는 Player를 조회할 수단이 없다
 *       (PlayerRepository 미주입). 주입이 생기면 생성자와 함께 이 파일도 갱신하고
 *       playerName 단언을 추가할 것 — 아래 getMyHoldings 테스트는 그때까지
 *       playerName을 단언하지 않는다.</li>
 *   <li><b>체결 이력 없는 보유 종목의 lastPricePt:</b> 기준가 규칙(D16)대로면 상장가
 *       폴백이어야 하는데 상장가도 Player에 있다 — 위와 같은 사유로 공백.</li>
 * </ol>
 */
@Disabled("6단계: 체결·보유 종목 사용자 조회 구현 후 활성화")
class MarketQueryServiceTest {

    private static final long PLAYER_ID = 1L;
    private static final long MEMBER_ID = 10L;

    private final OrderRepository orderRepository = mock(OrderRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final MarketQueryService service =
            new MarketQueryService(orderRepository, tradeRepository, holdingRepository);

    private Trade tradeOf(long price, long quantity, Instant executedAt) {
        Trade trade = mock(Trade.class);
        when(trade.getPlayerId()).thenReturn(PLAYER_ID);
        when(trade.getPrice()).thenReturn(price);
        when(trade.getQuantity()).thenReturn(quantity);
        when(trade.getExecutedAt()).thenReturn(executedAt);
        return trade;
    }

    @Nested
    @DisplayName("getRecentTrades — 최근 체결 이력")
    class RecentTrades {

        @Test
        @DisplayName("최근 체결 50건 조회 결과를 최신순 그대로 (price, quantity, executedAt)로 변환한다")
        void mapsRecentTrades() {
            // given — 리포지토리 파생 쿼리(findTop50…OrderByIdDesc)가 이미 최신순을 보장한다
            Instant t2 = Instant.parse("2026-07-22T10:05:00Z");
            Instant t1 = Instant.parse("2026-07-22T10:00:00Z");
            Trade latestTrade = tradeOf(5_030L, 10L, t2);
            Trade previousTrade = tradeOf(5_000L, 3L, t1);
            when(tradeRepository.findTop50ByPlayerIdOrderByIdDesc(PLAYER_ID))
                    .thenReturn(List.of(latestTrade, previousTrade));

            // when
            List<TradeResponse> responses = service.getRecentTrades(PLAYER_ID);

            // then — 순서 유지 + 필드 그대로. 재정렬·필터링은 이 계층의 일이 아니다
            assertEquals(2, responses.size());
            assertEquals(new TradeResponse(5_030L, 10L, t2), responses.get(0));
            assertEquals(new TradeResponse(5_000L, 3L, t1), responses.get(1));
        }

        @Test
        @DisplayName("체결 이력이 없으면 빈 목록 — null 아님")
        void emptyHistory() {
            when(tradeRepository.findTop50ByPlayerIdOrderByIdDesc(PLAYER_ID)).thenReturn(List.of());

            assertEquals(List.of(), service.getRecentTrades(PLAYER_ID));
        }
    }

    @Nested
    @DisplayName("getMyHoldings — 내 보유 목록")
    class MyHoldings {

        @Test
        @DisplayName("보유 행을 (playerId, 수량, 예약 수량, 최근 체결가)로 변환한다")
        void mapsHoldings() {
            // given — 15주 보유 중 5주는 매도 주문에 예약(lockedQuantity).
            // 최근 체결가 5,030pt가 시장 가격(D16: 최신 체결가 = 시장가)이다.
            Holding holding = mock(Holding.class);
            when(holding.getMemberId()).thenReturn(MEMBER_ID);
            when(holding.getPlayerId()).thenReturn(PLAYER_ID);
            when(holding.getQuantity()).thenReturn(15L);
            when(holding.getLockedQuantity()).thenReturn(5L);
            when(holding.getTotalCost()).thenReturn(75_000_000L);   // 평단 5,000pt — DTO에 자리가 없어 아직 단언 못 함
            when(holdingRepository.findByMemberId(MEMBER_ID)).thenReturn(List.of(holding));
            Trade latestTrade = tradeOf(5_030L, 10L, Instant.parse("2026-07-22T10:05:00Z"));
            when(tradeRepository.findTopByPlayerIdOrderByIdDesc(PLAYER_ID))
                    .thenReturn(Optional.of(latestTrade));

            // when
            List<HoldingResponse> responses = service.getMyHoldings(MEMBER_ID);

            // then — playerName은 조회 수단 미주입으로 단언 제외 (클래스 javadoc 3번)
            assertEquals(1, responses.size());
            HoldingResponse response = responses.get(0);
            assertEquals(PLAYER_ID, response.playerId());
            assertEquals(15L, response.quantity());
            assertEquals(5L, response.lockedQuantity());
            assertEquals(5_030L, response.lastPricePt());
        }

        @Test
        @DisplayName("보유가 없으면 빈 목록")
        void noHoldings() {
            when(holdingRepository.findByMemberId(MEMBER_ID)).thenReturn(List.of());

            assertEquals(List.of(), service.getMyHoldings(MEMBER_ID));
        }
    }
}
