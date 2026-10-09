package com.dfkef.footballstock.user.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotStrategyType;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.market.service.PortfolioValuationService;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.dto.AdminMemberResponse;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

class AdminMemberServiceTest {
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final BotConfigRepository botConfigRepository = mock(BotConfigRepository.class);
    private final PortfolioValuationService valuationService = mock(PortfolioValuationService.class);
    private final AdminMemberService service = new AdminMemberService(
            memberRepository, walletRepository, botConfigRepository, valuationService);

    @Test
    void memberPageCombinesWalletAndSharedValuationWithoutExposingPassword() {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(member.getEmail()).thenReturn("a@test.com");
        when(member.getNickname()).thenReturn("one");
        when(member.getRole()).thenReturn(Role.USER);
        PageRequest pageRequest = PageRequest.of(0, 20, Sort.by("id"));
        when(memberRepository.findAdminMembers(null, Role.USER, false, pageRequest))
                .thenReturn(new PageImpl<>(List.of(member), pageRequest, 1));
        Wallet wallet = Wallet.createEmpty(1L);
        wallet.deposit(10_000L);
        wallet.reserve(3_000L);
        when(walletRepository.findAllById(List.of(1L))).thenReturn(List.of(wallet));
        when(valuationService.totalAssetUnits(List.of(1L))).thenReturn(Map.of(1L, 25_000L));

        AdminMemberResponse.Members response = service.getMembers(null, Role.USER, false, 0, 20);

        assertEquals(1L, response.totalElements());
        assertEquals(7L, response.content().getFirst().balancePt());
        assertEquals(3L, response.content().getFirst().lockedBalancePt());
        assertEquals(25L, response.content().getFirst().totalAssetPt());
        assertEquals("a@test.com", response.content().getFirst().email());
    }

    @Test
    void botPageIncludesStrategyAndLifecycleAlongsideAssets() {
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(2L);
        when(member.getRole()).thenReturn(Role.BOT);
        Player player = mock(Player.class);
        when(player.getId()).thenReturn(3L);
        BotConfig bot = BotConfig.create(member, player, BotStrategyType.VALUE, "{}", Instant.EPOCH);
        PageRequest pageRequest = PageRequest.of(0, 20, Sort.by("botId"));
        when(botConfigRepository.findAdminBots(null, 3L, BotStrategyType.VALUE, null, pageRequest))
                .thenReturn(new PageImpl<>(List.of(bot), pageRequest, 1));
        when(walletRepository.findAllById(List.of(2L))).thenReturn(List.of(Wallet.createEmpty(2L)));
        when(valuationService.totalAssetUnits(List.of(2L))).thenReturn(Map.of(2L, 0L));

        AdminMemberResponse.Bots response = service.getBots(null, 3L, BotStrategyType.VALUE, null, 0, 20);

        assertEquals("VALUE", response.content().getFirst().strategy());
        assertEquals("ACTIVE", response.content().getFirst().status());
        assertEquals(3L, response.content().getFirst().playerId());
    }

    @Test
    void rejectsPageSizesAboveMaximum() {
        assertThrows(IllegalArgumentException.class, () -> service.getMembers(null, null, null, 0, 101));
        assertThrows(IllegalArgumentException.class, () -> service.getBots(null, null, null, null, -1, 20));
    }
}
