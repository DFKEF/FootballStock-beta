package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.feed.repository.FixtureRepository;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.dto.HoldingQueryResponse;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.player.repository.TeamRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** {@link HoldingQueryService}의 현재 보유 평가 계약을 검증한다. */
class HoldingQueryServiceTest {

    private static final long MEMBER_ID = 10L;
    private static final long PLAYER_ID = 1L;

    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final AccountTransactionRepository accountTransactionRepository =
            mock(AccountTransactionRepository.class);
    private final FixtureRepository fixtureRepository = mock(FixtureRepository.class);
    private final Clock clock = Clock.fixed(
            Instant.parse("2026-08-27T00:00:00Z"), ZoneOffset.UTC);
    private final HoldingQueryService service = new HoldingQueryService(
            holdingRepository,
            tradeRepository,
            playerRepository,
            mock(TeamRepository.class),
            accountTransactionRepository,
            fixtureRepository,
            clock);

    @Test
    @DisplayName("예약 수량을 포함해 평가하고 누적 배당을 더해 총수익을 계산한다")
    void evaluatesOwnedQuantityAndTotalProfit() {
        Holding holding = holding(10L, 5L, 75_000_000L);
        Player player = player(5_000L);
        Trade latestTrade = trade(5_030L);
        AccountTransactionRepository.CumulativeDividend dividend = dividend(120_000L);

        when(holdingRepository.findByMemberId(MEMBER_ID)).thenReturn(List.of(holding));
        when(playerRepository.findAllById(List.of(PLAYER_ID))).thenReturn(List.of(player));
        when(tradeRepository.findLatestByPlayerIdIn(List.of(PLAYER_ID)))
                .thenReturn(List.of(latestTrade));
        when(accountTransactionRepository.findCumulativeDividendByMemberIdAndPlayerIdIn(
                MEMBER_ID, List.of(PLAYER_ID)))
                .thenReturn(List.of(dividend));

        HoldingQueryResponse.Holding response = service.getMyHoldings(MEMBER_ID).get(0);

        assertEquals(PLAYER_ID, response.playerId());
        assertEquals("Erling Haaland", response.playerName());
        assertEquals(10L, response.quantity());
        assertEquals(5L, response.lockedQuantity());
        assertEquals(5_030L, response.lastPricePt());
        assertEquals(75_000_000L, response.totalCostUnit());
        assertEquals(5_000_000L, response.averagePriceUnit());
        assertEquals(75_450_000L, response.marketValueUnit());
        assertEquals(450_000L, response.unrealizedPnlUnit());
        assertEquals(120_000L, response.cumulativeDividendUnit());
        assertEquals(570_000L, response.totalProfitUnit());
    }

    @Test
    @DisplayName("최근 체결이 없으면 상장가로 평가하고 배당이 없으면 0으로 계산한다")
    void fallsBackToListingPrice() {
        Holding holding = holding(4L, 1L, 9_000_000L);
        Player player = player(2_000L);

        when(holdingRepository.findByMemberId(MEMBER_ID)).thenReturn(List.of(holding));
        when(playerRepository.findAllById(List.of(PLAYER_ID))).thenReturn(List.of(player));
        when(tradeRepository.findLatestByPlayerIdIn(List.of(PLAYER_ID))).thenReturn(List.of());
        when(accountTransactionRepository.findCumulativeDividendByMemberIdAndPlayerIdIn(
                MEMBER_ID, List.of(PLAYER_ID)))
                .thenReturn(List.of());

        HoldingQueryResponse.Holding response = service.getMyHoldings(MEMBER_ID).get(0);

        assertEquals(2_000L, response.lastPricePt());
        assertEquals(10_000_000L, response.marketValueUnit());
        assertEquals(1_000_000L, response.unrealizedPnlUnit());
        assertEquals(0L, response.cumulativeDividendUnit());
        assertEquals(1_000_000L, response.totalProfitUnit());
    }

    @Test
    @DisplayName("수량과 예약 수량이 모두 0인 행은 보유 목록에서 제외한다")
    void excludesZeroQuantityRows() {
        Holding emptyHolding = holding(0L, 0L, 0L);
        when(holdingRepository.findByMemberId(MEMBER_ID))
                .thenReturn(List.of(emptyHolding));

        assertEquals(List.of(), service.getMyHoldings(MEMBER_ID));
        verifyNoInteractions(tradeRepository, playerRepository, accountTransactionRepository);
    }

    private Holding holding(long quantity, long lockedQuantity, long totalCostUnit) {
        Holding holding = mock(Holding.class);
        when(holding.getMemberId()).thenReturn(MEMBER_ID);
        when(holding.getPlayerId()).thenReturn(PLAYER_ID);
        when(holding.getQuantity()).thenReturn(quantity);
        when(holding.getLockedQuantity()).thenReturn(lockedQuantity);
        when(holding.getTotalCost()).thenReturn(totalCostUnit);
        return holding;
    }

    private Player player(long listingPricePt) {
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(PLAYER_ID);
        when(player.getName()).thenReturn("Erling Haaland");
        when(player.getListingPrice()).thenReturn(listingPricePt);
        return player;
    }

    private Trade trade(long pricePt) {
        Trade trade = mock(Trade.class);
        when(trade.getPlayerId()).thenReturn(PLAYER_ID);
        when(trade.getPrice()).thenReturn(pricePt);
        return trade;
    }

    private AccountTransactionRepository.CumulativeDividend dividend(long cumulativeDividendUnit) {
        AccountTransactionRepository.CumulativeDividend dividend =
                mock(AccountTransactionRepository.CumulativeDividend.class);
        when(dividend.getPlayerId()).thenReturn(PLAYER_ID);
        when(dividend.getCumulativeDividendUnit()).thenReturn(cumulativeDividendUnit);
        return dividend;
    }
}
