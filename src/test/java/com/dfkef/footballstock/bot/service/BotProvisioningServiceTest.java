package com.dfkef.footballstock.bot.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.lang.reflect.Field;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

class BotProvisioningServiceTest {

    private static final Instant NOW = Instant.parse("2026-08-20T00:00:00Z");
    private static final long PLAYER_ID = 7L;

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final BotConfigRepository botConfigRepository = mock(BotConfigRepository.class);
    private final AccountTransactionService accountTransactionService = mock(AccountTransactionService.class);
    private final BotProvisioningService service = new BotProvisioningService(
            memberRepository,
            walletRepository,
            holdingRepository,
            botConfigRepository,
            accountTransactionService,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    @SuppressWarnings("unchecked")
    void provisionsOrderedBotsAssetsAndBalancedProvisioningLedgers() {
        Player player = mock(Player.class);
        org.mockito.Mockito.when(player.getId()).thenReturn(PLAYER_ID);
        org.mockito.Mockito.when(player.getListingPrice()).thenReturn(1L);
        org.mockito.Mockito.when(player.getTotalShares()).thenReturn(10_001L);
        doAnswer(invocation -> {
            int index = 1;
            for (Member member : (Iterable<Member>) invocation.getArgument(0)) {
                setId(member, (long) index++);
            }
            return invocation.getArgument(0);
        }).when(memberRepository).saveAll(any());

        service.provision(player);

        ArgumentCaptor<List<Member>> memberCaptor = ArgumentCaptor.forClass(List.class);
        verify(memberRepository).saveAll(memberCaptor.capture());
        List<Member> members = memberCaptor.getValue();
        assertEquals(41, members.size());
        assertTrue(members.stream().allMatch(member -> member.getRole() == Role.BOT));
        assertTrue(members.stream().allMatch(member -> member.getCreatedAt().equals(NOW)));
        assertEquals(41, members.stream().map(Member::getEmail).distinct().count());
        assertEquals(41, members.stream().map(Member::getNickname).distinct().count());
        assertTrue(members.stream().allMatch(member -> member.getNickname().length() <= 20));

        InOrder persistenceOrder = inOrder(memberRepository, walletRepository, holdingRepository, botConfigRepository);
        persistenceOrder.verify(memberRepository).saveAll(any());
        persistenceOrder.verify(memberRepository).flush();
        persistenceOrder.verify(walletRepository).saveAll(any());
        persistenceOrder.verify(holdingRepository).saveAll(any());
        persistenceOrder.verify(botConfigRepository).saveAll(any());

        ArgumentCaptor<List<Wallet>> walletCaptor = ArgumentCaptor.forClass(List.class);
        verify(walletRepository).saveAll(walletCaptor.capture());
        List<Wallet> wallets = walletCaptor.getValue();
        assertEquals(41, wallets.size());
        assertEquals(10_000L, wallets.getFirst().getBalance());
        assertEquals(0L, wallets.getFirst().getLockedBalance());
        assertEquals(8_200_000L, wallets.stream().skip(1).mapToLong(Wallet::getBalance).sum());
        assertEquals(List.of(218_667L, 218_667L, 218_666L),
                wallets.subList(14, 17).stream().map(Wallet::getBalance).toList());

        ArgumentCaptor<List<Holding>> holdingCaptor = ArgumentCaptor.forClass(List.class);
        verify(holdingRepository).saveAll(holdingCaptor.capture());
        List<Holding> holdings = holdingCaptor.getValue();
        assertEquals(1, holdings.size());
        assertEquals(1L, holdings.getFirst().getMemberId());
        assertEquals(PLAYER_ID, holdings.getFirst().getPlayerId());
        assertEquals(3_000L, holdings.getFirst().getQuantity());
        assertEquals(0L, holdings.getFirst().getTotalCost());

        ArgumentCaptor<List<BotConfig>> configCaptor = ArgumentCaptor.forClass(List.class);
        verify(botConfigRepository).saveAll(configCaptor.capture());
        List<BotConfig> configs = configCaptor.getValue();
        assertEquals(41, configs.size());
        assertEquals(List.of("MM", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC"),
                configs.stream().map(BotConfig::getStrategy).toList());
        assertTrue(configs.stream().allMatch(config -> config.getStatus() == BotLifecycleStatus.ACTIVE));
        assertTrue(configs.stream().allMatch(config -> config.getStatusChangedAt().equals(NOW)));
        assertEquals("{\"halfSpread\":0.006,\"quoteSize\":30,\"targetInventory\":3000,\"maxInventory\":3000,\"skewFactor\":0.02,\"maxAbsSkew\":0.02,\"latencySec\":0,\"i\":0}",
                configs.get(0).getParams());
        assertEquals("{\"alpha\":0.10,\"margin\":0.03,\"size\":0.05,\"latencySec\":120,\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":0}",
                configs.get(1).getParams());
        assertEquals("{\"alpha\":0.15,\"margin\":0.02,\"size\":0.10,\"latencySec\":60,\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":5}",
                configs.get(6).getParams());
        assertEquals("{\"alpha\":0.25,\"margin\":0.01,\"size\":0.20,\"latencySec\":30,\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":15}",
                configs.get(16).getParams());
        assertEquals("{\"lookbackTicks\":2,\"threshold\":0.005,\"size\":0.08,\"latencySec\":5,\"i\":0}",
                configs.get(17).getParams());
        assertEquals("{\"lookbackTicks\":3,\"threshold\":0.010,\"size\":0.08,\"latencySec\":5,\"i\":13}",
                configs.get(30).getParams());
        assertEquals("{\"dumpRate\":0.05,\"dumpPortion\":0.30,\"buyPortion\":0.05,\"recovery\":0.05,\"latencySec\":10,\"i\":0}",
                configs.get(31).getParams());
        assertEquals("{\"dumpRate\":0.05,\"dumpPortion\":0.50,\"buyPortion\":0.05,\"recovery\":0.05,\"latencySec\":10,\"i\":9}",
                configs.get(40).getParams());
        assertSequentialIndices(configs, "MM", 1);
        assertSequentialIndices(configs, "VALUE", 16);
        assertSequentialIndices(configs, "MOMENTUM", 14);
        assertSequentialIndices(configs, "PANIC", 10);

        ArgumentCaptor<List<AccountTransactionService.EntryLine>> ledgerCaptor = ArgumentCaptor.forClass(List.class);
        verify(accountTransactionService, org.mockito.Mockito.times(3)).record(org.mockito.ArgumentMatchers.isNull(), ledgerCaptor.capture());
        List<List<AccountTransactionService.EntryLine>> ledgerGroups = ledgerCaptor.getAllValues();
        assertEquals(TransactionReason.IPO_ALLOC, ledgerGroups.get(0).getFirst().reason());
        assertEquals(AccountType.TREASURY, ledgerGroups.get(0).getFirst().accountType());
        assertEquals(-3_000L, ledgerGroups.get(0).getFirst().shareDelta());
        assertEquals(3_000L, ledgerGroups.get(0).get(1).shareDelta());
        assertEquals(holdings.getFirst().getMemberId(), ledgerGroups.get(0).get(1).member().getId());
        assertEquals(holdings.getFirst().getQuantity(), ledgerGroups.get(0).get(1).shareDelta());
        assertEquals(TransactionReason.MM_FUNDING, ledgerGroups.get(1).getFirst().reason());
        assertEquals(AccountType.LIQUIDITY_POOL, ledgerGroups.get(1).getFirst().accountType());
        assertEquals(-10_000L, ledgerGroups.get(1).getFirst().cashDelta());
        assertEquals(TransactionReason.BOT_FUNDING, ledgerGroups.get(2).getFirst().reason());
        assertEquals(AccountType.LIQUIDITY_POOL, ledgerGroups.get(2).getFirst().accountType());
        assertEquals(-8_200_000L, ledgerGroups.get(2).getFirst().cashDelta());
        assertEquals(41, ledgerGroups.get(2).size());
        Map<Long, Long> walletBalanceByMemberId = wallets.stream()
                .collect(java.util.stream.Collectors.toMap(Wallet::getMemberId, Wallet::getBalance));
        for (AccountTransactionService.EntryLine fundingLine : ledgerGroups.get(2).subList(1, 41)) {
            assertEquals(AccountType.USER, fundingLine.accountType());
            assertEquals(walletBalanceByMemberId.get(fundingLine.member().getId()), fundingLine.cashDelta());
        }
        for (List<AccountTransactionService.EntryLine> ledgerGroup : ledgerGroups) {
            assertEquals(0L, ledgerGroup.stream().mapToLong(AccountTransactionService.EntryLine::cashDelta).sum());
            assertEquals(0L, ledgerGroup.stream().mapToLong(AccountTransactionService.EntryLine::shareDelta).sum());
        }
    }

    private static void setId(Member member, long id) {
        try {
            Field field = Member.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(member, id);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }

    private static void assertSequentialIndices(List<BotConfig> configs, String strategy, int count) {
        assertEquals(IntStream.range(0, count).boxed().toList(),
                configs.stream()
                        .filter(config -> config.getStrategy().equals(strategy))
                        .sorted(java.util.Comparator.comparing(config -> config.getMember().getId()))
                        .map(BotProvisioningServiceTest::indexInParams)
                        .toList());
    }

    private static int indexInParams(BotConfig config) {
        return Integer.parseInt(config.getParams().replaceAll(".*\\\"i\\\":(\\d+)}", "$1"));
    }
}
