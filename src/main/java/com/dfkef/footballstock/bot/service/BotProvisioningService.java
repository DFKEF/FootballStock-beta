package com.dfkef.footballstock.bot.service;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import com.dfkef.footballstock.user.domain.Role;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.MemberRepository;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/** 선수 상장 직후 시장조성·방향성 봇 계정과 초기 자산을 함께 만든다. */
@Service
@RequiredArgsConstructor
@Slf4j
public class BotProvisioningService {

    private static final long ALLOCATION_BP_DENOMINATOR = 10_000L;
    private static final long PERCENT_DENOMINATOR = 100L;
    private static final long DIRECTIONAL_FUNDING_MULTIPLIER = 8_200L;
    private static final long MARKET_MAKER_FUNDING_MULTIPLIER = 10L;
    private static final long MARKET_MAKER_SHARE_PERCENT = 30L;

    private final MemberRepository memberRepository;
    private final WalletRepository walletRepository;
    private final HoldingRepository holdingRepository;
    private final BotConfigRepository botConfigRepository;
    private final AccountTransactionService accountTransactionService;
    private final Clock clock;

    /**
     * MM 1명과 방향성 봇 40명을 만들고, 초기 현금·재고와 그 원장을 같은 호출에서 남긴다.
     * 이 서비스는 호출자의 트랜잭션에 참여하며 별도 트랜잭션을 열지 않는다.
     *
     * @param player 상장이 끝나 봇 유동성을 공급할 선수 종목
     */
    public void provision(Player player) {
        // 한 번의 상장 프로비저닝에서 회원 생성 시각과 봇 상태 시각을 맞춘다.
        Instant now = clock.instant();
        long marketMakerShares = Math.floorDiv(
                Math.multiplyExact(player.getTotalShares(), MARKET_MAKER_SHARE_PERCENT), PERCENT_DENOMINATOR);
        List<BotBatch> botBatchList = botBatches();

        // 영속 ID가 필요한 지갑·보유·설정보다 먼저, 정해진 순서로 봇 회원을 저장한다.
        List<Member> botMemberList = new ArrayList<>();
        String playerToken = Long.toUnsignedString(player.getId(), 36);
        int botNumber = 1;
        for (BotBatch botBatch : botBatchList) {
            for (int index = 1; index <= botBatch.count(); index++) {
                String botToken = Integer.toString(botNumber++, 36);
                String nickname = "b-" + playerToken + "-" + botToken;
                botMemberList.add(new Member(
                        "bot-" + playerToken + "-" + botToken + "@bot.local",
                        "BOT",
                        nickname,
                        Role.BOT,
                        now
                ));
            }
        }
        memberRepository.saveAll(botMemberList);
        memberRepository.flush();

        // 같은 전략 안에서는 저장 배치 경계와 무관하게 botId 순서로 i를 확정한다.
        Map<Member, Integer> strategyIndexByMember = strategyIndexes(botMemberList, botBatchList);

        // 초기 현금·MM 재고·활성 전략 설정을 만든다.
        long marketMakerFundingUnit = Math.multiplyExact(
                Math.multiplyExact(player.getListingPrice(), MARKET_MAKER_FUNDING_MULTIPLIER),
                Money.UNIT_PER_PT);
        long directionalFundingUnit = Math.multiplyExact(
                Math.multiplyExact(player.getListingPrice(), DIRECTIONAL_FUNDING_MULTIPLIER),
                Money.UNIT_PER_PT);
        List<Wallet> walletList = new ArrayList<>();
        List<BotConfig> botConfigList = new ArrayList<>();
        List<EntryLine> directionalFundingLines = new ArrayList<>();
        directionalFundingLines.add(new EntryLine(
                TransactionReason.BOT_FUNDING,
                AccountType.LIQUIDITY_POOL,
                null,
                player,
                -directionalFundingUnit,
                0L
        ));

        // 그룹 비율을 먼저 내림으로 나누고, 남은 unit은 표 순서로 한 unit씩 배분한다.
        List<Long> groupFundingUnitList = new ArrayList<>();
        long allocatedDirectionalFundingUnit = 0L;
        for (BotBatch botBatch : botBatchList) {
            long groupFundingUnit = Math.floorDiv(
                    Math.multiplyExact(directionalFundingUnit, botBatch.directionalFundingBp()),
                    ALLOCATION_BP_DENOMINATOR);
            groupFundingUnitList.add(groupFundingUnit);
            allocatedDirectionalFundingUnit = Math.addExact(allocatedDirectionalFundingUnit, groupFundingUnit);
        }
        long remainingGroupFundingUnit = Math.subtractExact(
                directionalFundingUnit, allocatedDirectionalFundingUnit);
        for (int batchIndex = 1; remainingGroupFundingUnit > 0L; batchIndex++) {
            groupFundingUnitList.set(batchIndex, Math.addExact(groupFundingUnitList.get(batchIndex), 1L));
            remainingGroupFundingUnit--;
        }

        int memberIndex = 0;
        for (int batchIndex = 0; batchIndex < botBatchList.size(); batchIndex++) {
            BotBatch botBatch = botBatchList.get(batchIndex);
            List<Member> batchMemberList = botMemberList.subList(memberIndex, memberIndex + botBatch.count()).stream()
                    .sorted(Comparator.comparing(Member::getId))
                    .toList();
            memberIndex += botBatch.count();
            long groupFundingUnit = groupFundingUnitList.get(batchIndex);
            long fundingPerBotUnit = Math.floorDiv(groupFundingUnit, botBatch.count());
            long remainingFundingUnit = Math.floorMod(groupFundingUnit, botBatch.count());

            for (int index = 1; index <= botBatch.count(); index++) {
                Member member = batchMemberList.get(index - 1);
                int strategyIndex = strategyIndexByMember.get(member);
                long fundingUnit = botBatch.directionalFundingBp() == 0L
                        ? marketMakerFundingUnit
                        : Math.addExact(fundingPerBotUnit, index <= remainingFundingUnit ? 1L : 0L);
                Wallet wallet = Wallet.createEmpty(member.getId());
                if (fundingUnit > 0L) {
                    wallet.deposit(fundingUnit);
                }
                walletList.add(wallet);
                botConfigList.add(BotConfig.create(
                        member,
                        player,
                        botBatch.strategy(),
                        paramsFor(botBatch, marketMakerShares, strategyIndex),
                        now
                ));

                if (botBatch.directionalFundingBp() > 0L) {
                    directionalFundingLines.add(new EntryLine(
                            TransactionReason.BOT_FUNDING,
                            AccountType.USER,
                            member,
                            player,
                            fundingUnit,
                            0L
                    ));
                }
            }
        }
        Wallet marketMakerWallet = walletList.getFirst();
        Holding marketMakerHolding = Holding.createEmpty(marketMakerWallet.getMemberId(), player.getId());
        if (marketMakerShares > 0L) {
            marketMakerHolding.addBought(marketMakerShares, 0L);
        }
        walletRepository.saveAll(walletList);
        holdingRepository.saveAll(List.of(marketMakerHolding));
        botConfigRepository.saveAll(botConfigList);

        // 세 초기 자산 사건을 정해진 원장 그룹 순서로 기록한다.
        Member marketMakerMember = botMemberList.getFirst();
        accountTransactionService.record(null, List.of(
                new EntryLine(
                        TransactionReason.IPO_ALLOC, AccountType.TREASURY, null, player,
                        0L, -marketMakerShares),
                new EntryLine(
                        TransactionReason.IPO_ALLOC, AccountType.USER, marketMakerMember, player,
                        0L, marketMakerShares)
        ));
        accountTransactionService.record(null, List.of(
                new EntryLine(
                        TransactionReason.MM_FUNDING, AccountType.LIQUIDITY_POOL, null, player,
                        -marketMakerFundingUnit, 0L),
                new EntryLine(
                        TransactionReason.MM_FUNDING, AccountType.USER, marketMakerMember, player,
                        marketMakerFundingUnit, 0L)
        ));
        accountTransactionService.record(null, directionalFundingLines);
        log.info("Bot provisioning completed. playerId={}, botCount={}, marketMakerShares={}",
                player.getId(), botMemberList.size(), marketMakerShares);
    }

    private static List<BotBatch> botBatches() {
        return List.of(
                new BotBatch("MM", 1, 0L, "MM"),
                new BotBatch("VALUE", 5, 1_200L, "CONSERVATIVE"),
                new BotBatch("VALUE", 8, 2_000L, "NEUTRAL"),
                new BotBatch("VALUE", 3, 800L, "AGGRESSIVE"),
                new BotBatch("MOMENTUM", 14, 3_500L, "MOMENTUM"),
                new BotBatch("PANIC", 10, 2_500L, "PANIC")
        );
    }

    private static Map<Member, Integer> strategyIndexes(List<Member> botMemberList, List<BotBatch> botBatchList) {
        Map<String, List<Member>> memberListByStrategy = new HashMap<>();
        int memberIndex = 0;
        for (BotBatch botBatch : botBatchList) {
            memberListByStrategy.computeIfAbsent(botBatch.strategy(), ignored -> new ArrayList<>())
                    .addAll(botMemberList.subList(memberIndex, memberIndex + botBatch.count()));
            memberIndex += botBatch.count();
        }

        Map<Member, Integer> strategyIndexByMember = new IdentityHashMap<>();
        memberListByStrategy.values().forEach(memberList -> {
            memberList.sort(Comparator.comparing(Member::getId));
            for (int index = 0; index < memberList.size(); index++) {
                strategyIndexByMember.put(memberList.get(index), index);
            }
        });
        return strategyIndexByMember;
    }

    private static String paramsFor(BotBatch botBatch, long marketMakerShares, int strategyIndex) {
        return switch (botBatch.profile()) {
            case "MM" -> "{\"halfSpread\":0.006,\"quoteSize\":30,\"targetInventory\":"
                    + marketMakerShares + ",\"maxInventory\":" + marketMakerShares
                    + ",\"skewFactor\":0.02,\"maxAbsSkew\":0.02,\"latencySec\":0,\"i\":0}";
            case "CONSERVATIVE" -> valueParams("0.10", "0.03", "0.05", 120, strategyIndex);
            case "NEUTRAL" -> valueParams("0.15", "0.02", "0.10", 60, strategyIndex);
            case "AGGRESSIVE" -> valueParams("0.25", "0.01", "0.20", 30, strategyIndex);
            case "MOMENTUM" -> "{\"lookbackTicks\":" + (2 + strategyIndex % 4)
                    + ",\"threshold\":" + momentumThreshold(strategyIndex)
                    + ",\"size\":0.08,\"latencySec\":5,\"i\":" + strategyIndex + "}";
            case "PANIC" -> "{\"dumpRate\":0.05,\"dumpPortion\":0."
                    + (30 + 5 * (strategyIndex % 5))
                    + ",\"buyPortion\":0.05,\"recovery\":0.05,\"latencySec\":"
                    + (10 + 5 * (strategyIndex % 3)) + ",\"i\":" + strategyIndex + "}";
            default -> throw new IllegalArgumentException("unknown bot profile: " + botBatch.profile());
        };
    }

    private static String valueParams(String alpha, String margin, String size, int latencySec, int strategyIndex) {
        return "{\"alpha\":" + alpha + ",\"margin\":" + margin + ",\"size\":" + size
                + ",\"latencySec\":" + latencySec
                + ",\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":"
                + strategyIndex + "}";
    }

    private static String momentumThreshold(int strategyIndex) {
        return switch (strategyIndex % 3) {
            case 0 -> "0.005";
            case 1 -> "0.010";
            default -> "0.015";
        };
    }

    private record BotBatch(String strategy, int count, long directionalFundingBp, String profile) {
    }
}
