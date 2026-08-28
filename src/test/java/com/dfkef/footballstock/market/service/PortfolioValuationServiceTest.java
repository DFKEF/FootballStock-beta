package com.dfkef.footballstock.market.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.market.repository.TradeRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PortfolioValuationServiceTest {

    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final TradeRepository tradeRepository = mock(TradeRepository.class);
    private final PlayerRepository playerRepository = mock(PlayerRepository.class);
    private final PortfolioValuationService service = new PortfolioValuationService(
            walletRepository, holdingRepository, tradeRepository, playerRepository);

    @Test
    @DisplayName("총자산은 예약 현금·예약 수량을 포함하고 체결이 없으면 상장가를 사용한다")
    void includesLockedAssetsAndFallsBackToListingPrice() {
        Wallet wallet = mock(Wallet.class);
        when(wallet.getBalance()).thenReturn(10_000_000L);
        when(wallet.getLockedBalance()).thenReturn(5_000_000L);
        when(walletRepository.findById(1L)).thenReturn(Optional.of(wallet));

        Holding holding = mock(Holding.class);
        when(holding.getPlayerId()).thenReturn(2L);
        when(holding.getQuantity()).thenReturn(2L);
        when(holding.getLockedQuantity()).thenReturn(1L);
        when(holdingRepository.findByMemberId(1L)).thenReturn(List.of(holding));

        Player player = mock(Player.class);
        when(player.getId()).thenReturn(2L);
        when(player.getListingPrice()).thenReturn(2_000L);
        when(playerRepository.findAllById(List.of(2L))).thenReturn(List.of(player));
        when(tradeRepository.findLatestByPlayerIdIn(List.of(2L))).thenReturn(List.of());

        long totalAssetUnit = service.totalAssetUnit(1L);

        assertEquals(21_000_000L, totalAssetUnit);
    }
}