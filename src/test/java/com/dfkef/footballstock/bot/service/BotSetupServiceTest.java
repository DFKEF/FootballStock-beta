package com.dfkef.footballstock.bot.service;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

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
import com.dfkef.footballstock.bot.repository.MarketMakerStateRepository;
import com.dfkef.footballstock.bot.strategy.MarketMakerOrderPlanCalculator;
import com.dfkef.footballstock.bot.strategy.ValueForecastCalculator;
import com.dfkef.footballstock.economy.dto.EntryLine;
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

class BotSetupServiceTest {

    private static final Instant NOW = Instant.parse("2026-08-20T00:00:00Z");
    private static final long PLAYER_ID = 7L;

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final WalletRepository walletRepository = mock(WalletRepository.class);
    private final HoldingRepository holdingRepository = mock(HoldingRepository.class);
    private final BotConfigRepository botConfigRepository = mock(BotConfigRepository.class);
    private final AccountTransactionService accountTransactionService = mock(AccountTransactionService.class);
    private final BotSetupService service = new BotSetupService(
            memberRepository,
            walletRepository,
            holdingRepository,
            botConfigRepository,
            accountTransactionService,
            mock(MarketMakerStateRepository.class),
            new MarketMakerOrderPlanCalculator(),
            new ValueForecastCalculator(),
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    @SuppressWarnings("unchecked")
    void preservesSixThousandPtPortfolioTotals() {
        Player player = mock(Player.class);
        org.mockito.Mockito.when(player.getId()).thenReturn(PLAYER_ID);
        org.mockito.Mockito.when(player.getListingPrice()).thenReturn(6_000L);
        org.mockito.Mockito.when(player.getTotalShares()).thenReturn(10_000L);
        doAnswer(invocation -> {
            int index = 1;
            for (Member member : (Iterable<Member>) invocation.getArgument(0)) {
                setId(member, (long) index++);
            }
            return invocation.getArgument(0);
        }).when(memberRepository).saveAll(any());

        service.setupBots(player, List.of());

        ArgumentCaptor<List<Wallet>> walletCaptor = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<List<Holding>> holdingCaptor = ArgumentCaptor.forClass(List.class);
        verify(walletRepository).saveAll(walletCaptor.capture());
        verify(holdingRepository).saveAll(holdingCaptor.capture());
        List<Wallet> wallets = walletCaptor.getValue();
        List<Holding> holdings = holdingCaptor.getValue();
        assertEquals(9_060_000_000L, wallets.getFirst().getBalance());
        assertEquals(1_500L, holdings.getFirst().getQuantity());
        assertEquals(24_714_000_000L, wallets.stream().skip(1).mapToLong(Wallet::getBalance).sum());
        assertEquals(4_081L, holdings.stream().skip(1).mapToLong(Holding::getQuantity).sum());
        assertEquals(5_581L, holdings.stream().mapToLong(Holding::getQuantity).sum());
        assertEquals(33_774_000_000L, wallets.stream().mapToLong(Wallet::getBalance).sum());
        assertEquals(67_260_000_000L, wallets.stream().mapToLong(Wallet::getBalance).sum()
                + holdings.stream().mapToLong(Holding::getQuantity).sum() * 6_000_000L);
        assertEquals(102L, holdings.get(31).getQuantity());
        assertEquals(618_000_000L, wallets.get(31).getBalance());
        assertEquals(612_000_000L, holdings.get(31).getTotalCost());
    }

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

        service.setupBots(player, List.of());

        ArgumentCaptor<List<Member>> memberCaptor = ArgumentCaptor.forClass(List.class);
        verify(memberRepository).saveAll(memberCaptor.capture());
        List<Member> members = memberCaptor.getValue();
        assertEquals(41, members.size());
        assertTrue(members.stream().allMatch(member -> member.getRole() == Role.BOT));
        assertTrue(members.stream().allMatch(member -> member.getCreatedAt().equals(NOW)));
        assertEquals(41, members.stream().map(Member::getEmail).distinct().count());
        assertEquals(41, members.stream().map(Member::getNickname).distinct().count());
        assertTrue(members.stream().allMatch(member -> member.getNickname().length() <= 20));
        assertEquals("mm-7-1", members.get(0).getNickname());
        assertTrue(members.subList(1, 17).stream()
                .allMatch(member -> member.getNickname().startsWith("val-7-")));
        assertTrue(members.subList(17, 31).stream()
                .allMatch(member -> member.getNickname().startsWith("mom-7-")));
        assertTrue(members.subList(31, 41).stream()
                .allMatch(member -> member.getNickname().startsWith("pan-7-")));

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
        assertEquals(1_510_000L, wallets.getFirst().getBalance());
        assertEquals(0L, wallets.getFirst().getLockedBalance());
        assertEquals(4_119_000L, wallets.stream().skip(1).mapToLong(Wallet::getBalance).sum());

        ArgumentCaptor<List<Holding>> holdingCaptor = ArgumentCaptor.forClass(List.class);
        verify(holdingRepository).saveAll(holdingCaptor.capture());
        List<Holding> holdings = holdingCaptor.getValue();
        assertEquals(41, holdings.size());
        assertEquals(1L, holdings.getFirst().getMemberId());
        assertEquals(PLAYER_ID, holdings.getFirst().getPlayerId());
        assertEquals(1_500L, holdings.getFirst().getQuantity());
        assertEquals(0L, holdings.getFirst().getTotalCost());
        assertEquals(4_081L, holdings.stream().skip(1).mapToLong(Holding::getQuantity).sum());
        for (int index = 1; index < 41; index++) {
            long budget = index <= 5 ? 196_800L : index <= 13 ? 205_000L
                    : index <= 16 ? (index <= 15 ? 218_667L : 218_666L)
                    : index <= 30 ? 205_000L : 205_000L;
            assertEquals(budget, wallets.get(index).getBalance() + holdings.get(index).getQuantity() * 1_000L);
            assertEquals(holdings.get(index).getQuantity() * 1_000L, holdings.get(index).getTotalCost());
        }

        ArgumentCaptor<List<BotConfig>> configCaptor = ArgumentCaptor.forClass(List.class);
        verify(botConfigRepository).saveAll(configCaptor.capture());
        List<BotConfig> configs = configCaptor.getValue();
        assertEquals(41, configs.size());
        assertEquals(List.of("MM", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "VALUE", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "MOMENTUM", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC", "PANIC"),
                configs.stream().map(config -> config.getStrategy().name()).toList());
        assertTrue(configs.stream().allMatch(config -> config.getStatus() == BotLifecycleStatus.ACTIVE));
        assertTrue(configs.stream().allMatch(config -> config.getStatusChangedAt().equals(NOW)));
        assertEquals("{\"halfSpread\":0.006,\"quoteSize\":30,\"targetInventory\":1500,\"maxInventory\":3000,\"skewFactor\":0.02,\"maxAbsSkew\":0.02,\"latencySec\":0,\"i\":0}",
                configs.get(0).getParams());
        assertEquals("{\"alpha\":0.10,\"margin\":0.03,\"size\":0.05,\"latencySec\":120,\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":0}",
                configs.get(1).getParams());
        assertEquals("{\"alpha\":0.15,\"margin\":0.02,\"size\":0.10,\"latencySec\":60,\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":5}",
                configs.get(6).getParams());
        assertEquals("{\"alpha\":0.25,\"margin\":0.01,\"size\":0.20,\"latencySec\":30,\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":15}",
                configs.get(16).getParams());
        assertEquals("{\"horizon\":\"SHORT\",\"size\":0.08,\"latencySec\":5,\"i\":0}",
                configs.get(17).getParams());
        assertEquals("{\"horizon\":\"LONG\",\"size\":0.08,\"latencySec\":5,\"i\":13}",
                configs.get(30).getParams());
        assertEquals("{\"dumpRate\":0.05,\"dumpPortion\":0.30,\"buyPortion\":0.05,\"recovery\":0.05,\"latencySec\":10,\"i\":0}",
                configs.get(31).getParams());
        assertEquals("{\"dumpRate\":0.05,\"dumpPortion\":0.50,\"buyPortion\":0.05,\"recovery\":0.05,\"latencySec\":10,\"i\":9}",
                configs.get(40).getParams());
        assertSequentialIndices(configs, BotStrategyType.MM, 1);
        assertSequentialIndices(configs, BotStrategyType.VALUE, 16);
        assertSequentialIndices(configs, BotStrategyType.MOMENTUM, 14);
        assertSequentialIndices(configs, BotStrategyType.PANIC, 10);

        ArgumentCaptor<List<EntryLine>> ledgerCaptor = ArgumentCaptor.forClass(List.class);
        verify(accountTransactionService, org.mockito.Mockito.times(4)).record(org.mockito.ArgumentMatchers.isNull(), ledgerCaptor.capture());
        List<List<EntryLine>> ledgerGroups = ledgerCaptor.getAllValues();
        assertEquals(TransactionReason.IPO_ALLOC, ledgerGroups.get(0).getFirst().reason());
        assertEquals(AccountType.TREASURY, ledgerGroups.get(0).getFirst().accountType());
        assertEquals(-1_500L, ledgerGroups.get(0).getFirst().shareDelta());
        assertEquals(1_500L, ledgerGroups.get(0).get(1).shareDelta());
        assertEquals(holdings.getFirst().getMemberId(), ledgerGroups.get(0).get(1).member().getId());
        assertEquals(holdings.getFirst().getQuantity(), ledgerGroups.get(0).get(1).shareDelta());
        assertEquals(TransactionReason.BOT_IPO_ALLOC, ledgerGroups.get(1).getFirst().reason());
        assertEquals(-4_081L, ledgerGroups.get(1).getFirst().shareDelta());
        assertEquals(41, ledgerGroups.get(1).size());
        assertEquals(TransactionReason.MM_FUNDING, ledgerGroups.get(2).getFirst().reason());
        assertEquals(AccountType.LIQUIDITY_POOL, ledgerGroups.get(2).getFirst().accountType());
        assertEquals(-1_510_000L, ledgerGroups.get(2).getFirst().cashDelta());
        assertEquals(TransactionReason.BOT_FUNDING, ledgerGroups.get(3).getFirst().reason());
        assertEquals(AccountType.LIQUIDITY_POOL, ledgerGroups.get(3).getFirst().accountType());
        assertEquals(-4_119_000L, ledgerGroups.get(3).getFirst().cashDelta());
        assertEquals(41, ledgerGroups.get(3).size());
        Map<Long, Long> walletBalanceByMemberId = wallets.stream()
                .collect(java.util.stream.Collectors.toMap(Wallet::getMemberId, Wallet::getBalance));
        for (EntryLine fundingLine : ledgerGroups.get(3).subList(1, 41)) {
            assertEquals(AccountType.USER, fundingLine.accountType());
            assertEquals(walletBalanceByMemberId.get(fundingLine.member().getId()), fundingLine.cashDelta());
        }
        for (List<EntryLine> ledgerGroup : ledgerGroups) {
            assertEquals(0L, ledgerGroup.stream().mapToLong(EntryLine::cashDelta).sum());
            assertEquals(0L, ledgerGroup.stream().mapToLong(EntryLine::shareDelta).sum());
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

    private static void assertSequentialIndices(List<BotConfig> configs, BotStrategyType strategy, int count) {
        assertEquals(IntStream.range(0, count).boxed().toList(),
                configs.stream()
                        .filter(config -> config.getStrategy() == strategy)
                        .sorted(java.util.Comparator.comparing(config -> config.getMember().getId()))
                        .map(BotSetupServiceTest::indexInParams)
                        .toList());
    }

    private static int indexInParams(BotConfig config) {
        return Integer.parseInt(config.getParams().replaceAll(".*\\\"i\\\":(\\d+)}", "$1"));
    }
}
