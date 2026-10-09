package com.dfkef.footballstock.bot.service;

import com.dfkef.footballstock.bot.domain.BotStrategyType;

import com.dfkef.footballstock.bot.domain.BotConfig;
import com.dfkef.footballstock.bot.domain.MarketMakerState;
import com.dfkef.footballstock.bot.repository.BotConfigRepository;
import com.dfkef.footballstock.bot.repository.MarketMakerStateRepository;
import com.dfkef.footballstock.bot.strategy.MarketMakerOrderPlanCalculator;
import com.dfkef.footballstock.bot.strategy.ValueForecastCalculator;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.player.dto.SeasonAdjustedScoreSummary;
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

/**
 * 선수 상장 직후 시장조성·방향성 봇 계정과 초기 자산을 함께 만든다.
 * <p>
 * <b>호출하는 곳</b> — {@code ListingService.listPlayer}(상장 트랜잭션 안).
 * <p>
 * <b>봇 구성(종목당 41명)</b> — MM 1, VALUE 16(보수 5·중립 8·공격 3), MOMENTUM 14, PANIC 10.
 * <b>초기 자산</b> — MM은 30% 기준량의 절반과 나머지 평가액을 더한 현금, 방향성 봇은 상장가 × 8,200의 총자산 예산을 현금과 주식으로 나눠 받는다.
 * 현금은 {@code LIQUIDITY_POOL}에서, 주식은 {@code TREASURY}에서 나온다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class BotSetupService {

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
    private final MarketMakerStateRepository marketMakerStateRepository;
    private final MarketMakerOrderPlanCalculator marketMakerOrderPlanCalculator;
    private final ValueForecastCalculator valueForecastCalculator;
    private final Clock clock;

    /**
     * MM 1명과 방향성 봇 40명을 만들고, 초기 현금·재고와 그 거래 기록을 같은 호출에서 남긴다.
     * 이 서비스는 호출자의 트랜잭션에 참여하며 별도 트랜잭션을 열지 않는다.
     * <p>
     * <b>흐름</b>
     * <ol>
     *   <li>봇 회원 41명을 정해진 순서로 저장하고 {@code flush}해 ID를 받는다.</li>
     *   <li>전략마다 회원 ID 순으로 번호 {@code i}를 매긴다(파라미터를 결정론적으로 조금씩 다르게 하는 데 쓴다).</li>
     *   <li>방향성 총자산 예산을 그룹·봇별로 나누고, 주식 평가액을 뺀 현금을 지급한다.</li>
     *   <li>지갑·보유·봇 설정을 저장한다.</li>
     *   <li>주식 이전 두 묶음과 현금 지급 두 묶음을 거래 기록에 남긴다.</li>
     *   <li>수량 기반 MM 상태(N=0)를 만들고, 계산 가능한 출전 기준값을 선수에 저장한다.</li>
     * </ol>
     *
     * @param player 상장이 끝나 봇 유동성을 공급할 선수 종목
     * @param seasonSummaryList 최신 시즌이 앞에 오는 두 시즌의 E[S]₀ 계산 입력 — 출전 수·팀 경기 수를 p₀ 입력으로 쓴다
     */
    public void setupBots(Player player, List<SeasonAdjustedScoreSummary> seasonSummaryList) {
        /*
            1단계: 한 번의 상장 프로비저닝에서 회원 생성 시각과 봇 상태 시각을 맞춘다.
                  상장 때 계산한 출전 비율은 선수의 동결 기준값으로 저장한다
         */
        Instant now = clock.instant();

        if (seasonSummaryList.size() >= 2) {
            SeasonAdjustedScoreSummary recent = seasonSummaryList.getFirst();
            SeasonAdjustedScoreSummary previous = seasonSummaryList.getLast();
            player.setParticipationBaselinePpm(valueForecastCalculator.initialParticipationPpm(
                    recent.appearances(), recent.teamGames(), previous.appearances(), previous.teamGames()));
        }

        /*
            2단계: MM 기준량과 초기 재고를 정한다.
                  MM 기준량은 총 발행 주식의 30%(내림), 초기 재고는 그 절반이다
         */
        long marketMakerShares = Math.floorDiv(
                Math.multiplyExact(player.getTotalShares(), MARKET_MAKER_SHARE_PERCENT), PERCENT_DENOMINATOR);
        long initialMarketMakerShares = Math.floorDiv(marketMakerShares, 2L);

        List<BotBatch> botBatchList = botBatches();

        /*
            3단계: 영속 ID가 필요한 지갑·보유·설정보다 먼저, 정해진 순서로 봇 회원을 저장한다.
                  닉네임 앞에는 전략을 표시하고, 길이 제한 안에서 구분하려고 선수 ID와 봇 번호는 36진수로 쓴다
         */
        List<Member> botMemberList = new ArrayList<>();
        String playerToken = Long.toUnsignedString(player.getId(), 36);
        int botNumber = 1;

        for (BotBatch botBatch : botBatchList) {
            for (int index = 1; index <= botBatch.count(); index++) {
                String botToken = Integer.toString(botNumber++, 36);
                String nickname = botBatch.nicknameToken() + "-" + playerToken + "-" + botToken;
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

        /*
            4단계: 같은 전략 안에서는 저장 배치 경계와 무관하게 botId 순서로 i를 확정한다
         */
        Map<Member, Integer> strategyIndexByMember = strategyIndexes(botMemberList, botBatchList);

        /*
            5단계: 초기 현금·MM 재고·활성 전략 설정을 만들 금액과 목록을 준비한다
         */
        long listingPriceUnit = Math.multiplyExact(player.getListingPrice(), Money.UNIT_PER_PT);

        // MM 현금 = 상장가 × (10 + 기준량 중 주식으로 주지 않은 절반). 덜 준 주식의 평가액을 현금으로 대신 준다.
        long marketMakerFundingUnit = Math.multiplyExact(
                Math.addExact(MARKET_MAKER_FUNDING_MULTIPLIER,
                        Math.subtractExact(marketMakerShares, initialMarketMakerShares)), listingPriceUnit);
        long directionalFundingUnit = Math.multiplyExact(
                listingPriceUnit, DIRECTIONAL_FUNDING_MULTIPLIER);

        List<Wallet> walletList = new ArrayList<>();
        List<Holding> holdingList = new ArrayList<>();
        List<BotConfig> botConfigList = new ArrayList<>();
        List<EntryLine> directionalFundingLines = new ArrayList<>();
        List<EntryLine> directionalShareLines = new ArrayList<>();

        // 방향성 봇 전체에 실제로 준 현금·주식 합계. 유동성 풀·국고 쪽 한 줄씩으로 기록한다.
        long directionalCashUnit = 0L;
        long directionalShares = 0L;

        /*
            6단계: 방향성 총예산을 그룹별로 나눈다.
                  그룹 비율을 먼저 내림으로 나누고, 남은 unit은 표 순서로 한 unit씩 배분한다
         */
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

        /*
            7단계: 그룹 안에서 봇마다 현금·주식을 나누고, 지갑·보유·봇 설정과 거래 기록 줄을 만든다.
                  그룹 몫을 인원수로 내림해 나누고, 나머지 unit은 회원 ID 순으로 앞 봇부터 1 unit씩 더한다
         */
        int memberIndex = 0;
        for (int batchIndex = 0; batchIndex < botBatchList.size(); batchIndex++) {
            BotBatch botBatch = botBatchList.get(batchIndex);
            List<Member> batchMemberList = botMemberList.subList(memberIndex, memberIndex + botBatch.count())
                    .stream()
                    .sorted(Comparator.comparing(Member::getId))
                    .toList();
            memberIndex += botBatch.count();

            long groupFundingUnit = groupFundingUnitList.get(batchIndex);
            long fundingPerBotUnit = Math.floorDiv(groupFundingUnit, botBatch.count());
            long remainingFundingUnit = Math.floorMod(groupFundingUnit, botBatch.count());

            for (int index = 1; index <= botBatch.count(); index++) {
                Member member = batchMemberList.get(index - 1);
                int strategyIndex = strategyIndexByMember.get(member);

                // 방향성 예산의 최대 절반을 상장가 기준 주식으로, 나머지를 현금으로 배정한다.
                long budgetUnit = botBatch.directionalFundingBp() == 0L
                        ? marketMakerFundingUnit
                        : Math.addExact(fundingPerBotUnit, index <= remainingFundingUnit ? 1L : 0L);
                long shares = botBatch.directionalFundingBp() == 0L
                        ? initialMarketMakerShares
                        : Math.floorDiv(budgetUnit, Math.multiplyExact(2L, listingPriceUnit));
                long shareValueUnit = Math.multiplyExact(shares, listingPriceUnit);
                long fundingUnit = botBatch.directionalFundingBp() == 0L
                        ? budgetUnit : Math.subtractExact(budgetUnit, shareValueUnit);

                // 지갑에 현금을 넣는다.
                Wallet wallet = Wallet.createEmpty(member.getId());
                if (fundingUnit > 0L) {
                    wallet.deposit(fundingUnit);
                }
                walletList.add(wallet);

                // 매입 원가 — MM 운영 재고는 0, 방향성 봇은 상장가 평가액을 원가로 둔다.
                Holding holding = Holding.createEmpty(member.getId(), player.getId());
                if (shares > 0L) {
                    holding.addBought(shares, botBatch.directionalFundingBp() == 0L ? 0L : shareValueUnit);
                }
                holdingList.add(holding);

                // 전략 파라미터를 담은 봇 설정을 만든다.
                botConfigList.add(BotConfig.create(
                        member,
                        player,
                        botBatch.strategy(),
                        paramsFor(botBatch, initialMarketMakerShares, marketMakerShares, strategyIndex),
                        now
                ));

                // 방향성 봇이면 받은 현금·주식을 합계에 더하고, 받는 쪽 거래 기록 줄을 모은다.
                if (botBatch.directionalFundingBp() > 0L) {
                    directionalCashUnit = Math.addExact(directionalCashUnit, fundingUnit);
                    directionalShares = Math.addExact(directionalShares, shares);
                    directionalFundingLines.add(new EntryLine(
                            TransactionReason.BOT_FUNDING,
                            AccountType.USER,
                            member,
                            player,
                            fundingUnit,
                            0L
                    ));
                    directionalShareLines.add(new EntryLine(
                            TransactionReason.BOT_IPO_ALLOC, AccountType.USER, member, player, 0L, shares));
                }
            }
        }

        /*
            8단계: 봇별 받는 줄을 다 모은 뒤, 합계만큼 내보내는 줄(유동성 풀·국고)을 맨 앞에 넣어 묶음 합계를 0으로 맞춘다
         */
        directionalFundingLines.addFirst(new EntryLine(TransactionReason.BOT_FUNDING,
                AccountType.LIQUIDITY_POOL, null, player, -directionalCashUnit, 0L));
        directionalShareLines.addFirst(new EntryLine(TransactionReason.BOT_IPO_ALLOC,
                AccountType.TREASURY, null, player, 0L, -directionalShares));

        /*
            9단계: 지갑·보유·봇 설정을 저장한다
         */
        walletRepository.saveAll(walletList);
        holdingRepository.saveAll(holdingList);
        botConfigRepository.saveAll(botConfigList);

        /*
            10단계: 발행된 국고 주식을 이전하고, 실제 지급한 현금을 거래 기록에 남긴다.
                   MM 주식 이전 → 방향성 주식 이전 → MM 현금 지급 → 방향성 현금 지급 순서다
         */
        Member marketMakerMember = botMemberList.getFirst();

        accountTransactionService.record(null, List.of(
                new EntryLine(
                        TransactionReason.IPO_ALLOC, AccountType.TREASURY, null, player,
                        0L, -initialMarketMakerShares),
                new EntryLine(
                        TransactionReason.IPO_ALLOC, AccountType.USER, marketMakerMember, player,
                        0L, initialMarketMakerShares)
        ));
        accountTransactionService.record(null, directionalShareLines);
        accountTransactionService.record(null, List.of(
                new EntryLine(
                        TransactionReason.MM_FUNDING, AccountType.LIQUIDITY_POOL, null, player,
                        -marketMakerFundingUnit, 0L),
                new EntryLine(
                        TransactionReason.MM_FUNDING, AccountType.USER, marketMakerMember, player,
                        marketMakerFundingUnit, 0L)
        ));
        accountTransactionService.record(null, directionalFundingLines);

        /*
            11단계: 수량 기반 MM 가격표를 상장가로 고정하고 N=0으로 시작한다.
                   첫 호가는 다음 명령·틱의 정합화가 낸다
         */
        marketMakerStateRepository.save(MarketMakerState.create(
                player.getId(), marketMakerMember.getId(),
                marketMakerOrderPlanCalculator.calculateInitialPriceSettings(player.getListingPrice()), now));

        log.info("Bot provisioning completed. playerId={}, botCount={}, marketMakerShares={}",
                player.getId(), botMemberList.size(), initialMarketMakerShares);
    }

    /**
     * 종목 하나에 붙일 봇 묶음 표 — 전략, 인원, 방향성 현금 배분 비율(bp), 파라미터 성향.
     * <p>
     * 순서가 계약이다: 첫 줄이 MM이어야 첫 지갑을 MM으로 쓰고, 현금 나머지 배분도 이 순서를 따른다. 비율 합은 10,000bp다.
     */
    private static List<BotBatch> botBatches() {
        return List.of(
                new BotBatch(BotStrategyType.MM, "mm", 1, 0L, "MM"),
                new BotBatch(BotStrategyType.VALUE, "val", 5, 1_200L, "CONSERVATIVE"),
                new BotBatch(BotStrategyType.VALUE, "val", 8, 2_000L, "NEUTRAL"),
                new BotBatch(BotStrategyType.VALUE, "val", 3, 800L, "AGGRESSIVE"),
                new BotBatch(BotStrategyType.MOMENTUM, "mom", 14, 3_500L, "MOMENTUM"),
                new BotBatch(BotStrategyType.PANIC, "pan", 10, 2_500L, "PANIC")
        );
    }

    /** 같은 전략 봇끼리 회원 ID 오름차순으로 0부터 번호를 매긴다. VALUE는 성향 세 묶음을 합쳐 번호를 이어서 매긴다. */
    private static Map<Member, Integer> strategyIndexes(List<Member> botMemberList, List<BotBatch> botBatchList) {
        // 저장 순서대로 회원을 전략별로 모은다. VALUE의 성향 세 묶음은 한 목록이 된다.
        Map<BotStrategyType, List<Member>> memberListByStrategy = new HashMap<>();
        int memberIndex = 0;
        for (BotBatch botBatch : botBatchList) {
            memberListByStrategy.computeIfAbsent(botBatch.strategy(), ignored -> new ArrayList<>())
                    .addAll(botMemberList.subList(memberIndex, memberIndex + botBatch.count()));
            memberIndex += botBatch.count();
        }

        // 전략마다 회원 ID 오름차순으로 정렬해 0부터 번호를 붙인다.
        Map<Member, Integer> strategyIndexByMember = new IdentityHashMap<>();
        memberListByStrategy.values().forEach(memberList -> {
            memberList.sort(Comparator.comparing(Member::getId));
            for (int index = 0; index < memberList.size(); index++) {
                strategyIndexByMember.put(memberList.get(index), index);
            }
        });

        return strategyIndexByMember;
    }

    /** 성향별 전략 파라미터 JSON을 만든다. 번호 {@code i}로 MOMENTUM의 lookback·임계값과 PANIC의 투매 비율·반응 지연을 결정론적으로 바꾼다. */
    private static String paramsFor(BotBatch botBatch, long initialMarketMakerShares, long marketMakerShares,
                                    int strategyIndex) {
        return switch (botBatch.profile()) {
            case "MM" -> "{\"halfSpread\":0.006,\"quoteSize\":30,\"targetInventory\":"
                    + initialMarketMakerShares + ",\"maxInventory\":" + marketMakerShares
                    + ",\"skewFactor\":0.02,\"maxAbsSkew\":0.02,\"latencySec\":0,\"i\":0}";
            case "CONSERVATIVE" -> valueParams("0.10", "0.03", "0.05", 120, strategyIndex);
            case "NEUTRAL" -> valueParams("0.15", "0.02", "0.10", 60, strategyIndex);
            case "AGGRESSIVE" -> valueParams("0.25", "0.01", "0.20", 30, strategyIndex);
            case "MOMENTUM" -> "{\"horizon\":\"" + (strategyIndex < 5 ? "SHORT" : strategyIndex < 10 ? "MEDIUM" : "LONG") + "\""
                    + ",\"size\":0.08,\"latencySec\":5,\"i\":" + strategyIndex + "}";
            case "PANIC" -> "{\"dumpRate\":0.05,\"dumpPortion\":0."
                    + (30 + 5 * (strategyIndex % 5))
                    + ",\"buyPortion\":0.05,\"recovery\":0.05,\"latencySec\":"
                    + (10 + 5 * (strategyIndex % 3)) + ",\"i\":" + strategyIndex + "}";
            default -> throw new IllegalArgumentException("unknown bot profile: " + botBatch.profile());
        };
    }

    /**
     * VALUE 성향 파라미터 JSON. 뉴스 계수(부상 0.9·출전 정지 0.95·복귀 1.05)는 세 성향이 같다.
     * p·q 반영률은 기존 {@code alpha}를 기본으로 쓰며, 설정에 {@code alphaP}·{@code alphaQ}가 있으면 각각 적용한다.
     */
    private static String valueParams(String alpha, String margin, String size, int latencySec, int strategyIndex) {
        return "{\"alpha\":" + alpha
                + ",\"margin\":" + margin + ",\"size\":" + size
                + ",\"latencySec\":" + latencySec
                + ",\"newsFactorMilli\":{\"INJURY\":900,\"SUSPENSION\":950,\"RETURN\":1050},\"i\":"
                + strategyIndex + "}";
    }

    /**
     * 봇 묶음 표의 한 줄.
     *
     * @param strategy {@code bot_config.strategy} 값(MM·VALUE·MOMENTUM·PANIC)
     * @param nicknameToken 닉네임 앞에 붙여 전략을 알아보게 하는 짧은 표시
     * @param count 이 묶음의 봇 수
     * @param directionalFundingBp 방향성 예산 중 이 묶음 몫(bp). MM은 0
     * @param profile 파라미터 성향 키 — {@link #paramsFor}의 분기 기준
     */
    private record BotBatch(
            BotStrategyType strategy,
            String nicknameToken,
            int count,
            long directionalFundingBp,
            String profile
    ) {
    }
}
