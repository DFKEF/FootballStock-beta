package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.domain.Trade;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

class PortfolioValuationServiceTest {

    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PortfolioValuationService service = new PortfolioValuationService(
            walletRepository, holdingRepository, tradeRepository, playerRepository);

    @Test
    void bulkValuationIncludesReservedAssetsForEveryMember() {
        Wallet firstWallet = Wallet.createEmpty(1L);
        firstWallet.deposit(10_000L);
        firstWallet.reserve(4_000L);
        Wallet secondWallet = Wallet.createEmpty(2L);
        secondWallet.deposit(20_000L);
        when(walletRepository.findAllById(List.of(1L, 2L))).thenReturn(List.of(firstWallet, secondWallet));
        Holding holding = Holding.createEmpty(1L, 3L);
        holding.addBought(3L, 15_000L);
        holding.reserve(1L);
        when(holdingRepository.findByMemberIdIn(List.of(1L, 2L))).thenReturn(List.of(holding));
        Player player = Player.builder().listingPrice(5L).build();
        ReflectionTestUtils.setField(player, "id", 3L);
        when(playerRepository.findAllById(List.of(3L))).thenReturn(List.of(player));
        when(tradeRepository.findLatestByPlayerIdIn(List.of(3L))).thenReturn(List.of());

        assertEquals(Map.of(1L, 25_000L, 2L, 20_000L), service.totalAssetUnits(List.of(1L, 2L)));
        verify(tradeRepository).findLatestByPlayerIdIn(List.of(3L));
        verify(playerRepository).findAllById(List.of(3L));
    }

    @ParameterizedTest
    @CsvSource({"false, 21000000", "true, 24000000"})
    @DisplayName("총자산은 잠금 자산을 포함하고 최신 체결가를 상장가보다 우선한다")
    void includesLockedAssetsAndFallsBackToListingPrice(boolean hasTrade, long expectedTotal) {
        Wallet wallet = Wallet.createEmpty(1L);
        wallet.deposit(15_000_000L);
        wallet.reserve(5_000_000L);
        when(walletRepository.findById(1L)).thenReturn(Optional.of(wallet));

        Holding holding = Holding.createEmpty(1L, 2L);
        holding.addBought(3L, 6_000_000L);
        holding.reserve(1L);
        when(holdingRepository.findByMemberId(1L)).thenReturn(List.of(holding));

        Player player = Player.builder().listingPrice(2_000L).build();
        ReflectionTestUtils.setField(player, "id", 2L);
        when(playerRepository.findAllById(List.of(2L))).thenReturn(List.of(player));
        when(tradeRepository.findLatestByPlayerIdIn(List.of(2L))).thenReturn(hasTrade
                ? List.of(Trade.builder().playerId(2L).price(3_000L).build()) : List.of());

        long totalAssetUnit = service.totalAssetUnit(1L);

        assertEquals(expectedTotal, totalAssetUnit);
    }
}
