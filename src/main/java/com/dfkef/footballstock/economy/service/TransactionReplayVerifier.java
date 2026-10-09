package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.dto.IntegrityMismatchType;
import com.dfkef.footballstock.bot.domain.BotLifecycleStatus;
import java.util.EnumMap;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.market.domain.Holding;
import com.dfkef.footballstock.market.repository.HoldingRepository;
import com.dfkef.footballstock.user.domain.Wallet;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 거래 기록 재생 검사기 — 거래 기록을 처음부터 다시 합산해 지금의 지갑·보유와 맞는지 확인한다(§4.3, §6.3).
 * <p>
 * <b>왜 있나</b> — 지갑·보유는 "현재 상태"이고 거래 기록은 "왜 그렇게 됐는지"의 기록이다.
 * 둘이 어긋나면 어딘가에서 기록 없이 돈·주식이 움직였다는 뜻이다. 이 안전망이 있으면 정합성 버그가
 * "조용한 손상"이 아니라 즉시 드러나는 불일치가 된다.
 * <p>
 * <b>호출하는 곳</b> — {@code AdminIntegrityController}({@code GET /api/admin/integrity})와 통합 테스트.
 * 전체 거래 기록·지갑·보유를 메모리로 읽는 관리자 점검용 계산이다.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TransactionReplayVerifier {

    private final AccountTransactionRepository accountTransactionRepository;
    private final HoldingRepository holdingRepository;
    private final WalletRepository walletRepository;

    /**
     * 거래 기록을 재생해 정합성을 검증한다.
     * <p>
     * <b>흐름</b> (§4.3 검증 도구 + §6.3 불변식)
     * <ol>
     *   <li>거래 기록 전체를 한 번 훑으며 묶음별·회원별·(회원, 선수)별·선수별 합계를 만든다
     *   <li>묶음({@code groupId})별 {@code Σcash = 0}·{@code Σshare = 0}을 확인한다
     *   <li>선수별 주식 합이 0인지 확인한다 — 발행 상대 계좌({@code SHARE_ISSUER})의 음수까지 더하므로 새거나 생긴 주식이 없으면 0이다 (§6.3-2)
     *   <li>재생한 회원 현금·보유 주식에 음수가 없는지 확인한다 (§6.3-3)
     *   <li>현재 상태와 대조한다 — 대조식은 반드시 <b>예약 포함 합계</b>다:
     *       {@code wallet.balance + lockedBalance} / {@code holding.quantity + lockedQuantity}.
     *       예약은 소유권 이동이 아니라 잠금이라 거래 기록에 남지 않으므로, 가용분만 대조하면 미체결 주문 하나로도 오탐이 난다
     * </ol>
     * 함께 통화량 지표(유통량·누적 발행·누적 소각)도 산출한다 — 회계 균형과 통화 보존은 다른 질문이다(D24).
     *
     * @return 정합성 판정과 통화량 지표를 담은 보고서
     */
    @Transactional(readOnly = true)
    public IntegrityReport verify() {
        List<AccountTransaction> transactions = accountTransactionRepository.findAll();
        List<String> mismatches = new ArrayList<>();
        // 분류별 건수는 0으로 모두 채워 두어, 불일치가 없는 분류도 응답에 나오게 한다.
        Map<IntegrityMismatchType, Long> mismatchCounts = new EnumMap<>(IntegrityMismatchType.class);
        for (IntegrityMismatchType type : IntegrityMismatchType.values()) {
            mismatchCounts.put(type, 0L);
        }

        /*
            재생 결과를 모으는 합계들
            cashByGroup·sharesByGroup : 사건(groupId)별 합 — 0이어야 한다
            cashByMember              : 회원별 현금 기대값 — 지갑 balance + lockedBalance와 대조
            sharesByHolding           : (회원, 선수)별 주식 기대값 — 보유 quantity + lockedQuantity와 대조
            sharesByPlayer            : 선수별 주식 합(시스템 계좌 포함) — 0이어야 한다
         */
        Map<String, Long> cashByGroup = new HashMap<>();
        Map<String, Long> sharesByGroup = new HashMap<>();
        Map<Long, Long> cashByMember = new HashMap<>();
        Map<HoldingKey, Long> sharesByHolding = new HashMap<>();
        Map<Long, Long> sharesByPlayer = new HashMap<>();

        // 통화량 지표: 유통량 = USER 현금 합, 누적 발행 = 발행처(풀)에서 나간 돈, 누적 소각 = FEE_SINK로 들어온 돈.
        long circulatingSupplyUnit = 0L;
        long totalIssuedUnit = 0L;
        long totalBurnedUnit = 0L;

        for (AccountTransaction transaction : transactions) {
            cashByGroup.merge(transaction.getGroupId(), transaction.getCashDelta(), Long::sum);
            sharesByGroup.merge(transaction.getGroupId(), transaction.getShareDelta(), Long::sum);

            if (transaction.getShareDelta() != 0L) {
                if (transaction.getPlayer() == null) {
                    mismatchCounts.merge(IntegrityMismatchType.SHARE_WITHOUT_PLAYER, 1L, Long::sum);
                    mismatches.add("transaction id=" + transaction.getId()
                            + " has shareDelta without player");
                } else {
                    sharesByPlayer.merge(
                            transaction.getPlayer().getId(),
                            transaction.getShareDelta(),
                            Long::sum);
                }
            }

            AccountType accountType = transaction.getAccountType();
            if (accountType == AccountType.USER) {
                circulatingSupplyUnit += transaction.getCashDelta();

                if (transaction.getMember() == null) {
                    mismatchCounts.merge(IntegrityMismatchType.USER_WITHOUT_MEMBER, 1L, Long::sum);
                    mismatches.add("USER transaction id=" + transaction.getId() + " has no member");
                    continue;
                }

                Long memberId = transaction.getMember().getId();
                cashByMember.merge(memberId, transaction.getCashDelta(), Long::sum);

                if (transaction.getShareDelta() != 0L && transaction.getPlayer() != null) {
                    HoldingKey key = new HoldingKey(memberId, transaction.getPlayer().getId());
                    sharesByHolding.merge(key, transaction.getShareDelta(), Long::sum);
                }
            } else if (accountType == AccountType.DIVIDEND_POOL
                    || accountType == AccountType.BONUS_POOL
                    || accountType == AccountType.LIQUIDITY_POOL) {
                // 발행처 행은 돈이 나가는 음수라 부호를 뒤집어 더한다.
                totalIssuedUnit -= transaction.getCashDelta();
            } else if (accountType == AccountType.FEE_SINK || accountType == AccountType.WITHDRAWAL_SINK) {
                // 수수료와 탈퇴로 포기한 현금은 모두 시장에서 사라진 돈이라 소각으로 더한다.
                totalBurnedUnit += transaction.getCashDelta();
            }
        }

        cashByGroup.forEach((groupId, sum) -> {
            if (sum != 0L) {
                mismatchCounts.merge(IntegrityMismatchType.GROUP_CASH_SUM, 1L, Long::sum);
                mismatches.add("groupId=" + groupId + " cash sum=" + sum);
            }
        });
        sharesByGroup.forEach((groupId, sum) -> {
            if (sum != 0L) {
                mismatchCounts.merge(IntegrityMismatchType.GROUP_SHARE_SUM, 1L, Long::sum);
                mismatches.add("groupId=" + groupId + " share sum=" + sum);
            }
        });
        sharesByPlayer.forEach((playerId, sum) -> {
            if (sum != 0L) {
                mismatchCounts.merge(IntegrityMismatchType.PLAYER_SHARE_SUM, 1L, Long::sum);
                mismatches.add("playerId=" + playerId + " share sum=" + sum);
            }
        });

        cashByMember.forEach((memberId, amount) -> {
            if (amount < 0L) {
                mismatchCounts.merge(IntegrityMismatchType.NEGATIVE_WALLET, 1L, Long::sum);
                mismatches.add("negative replayed wallet memberId=" + memberId + " amount=" + amount);
            }
        });
        sharesByHolding.forEach((key, quantity) -> {
            if (quantity < 0L) {
                mismatchCounts.merge(IntegrityMismatchType.NEGATIVE_HOLDING, 1L, Long::sum);
                mismatches.add("negative replayed holding memberId=" + key.memberId()
                        + " playerId=" + key.playerId() + " quantity=" + quantity);
            }
        });

        compareWallets(cashByMember, mismatches, mismatchCounts);
        compareHoldings(sharesByHolding, mismatches, mismatchCounts);
        // 은퇴한 봇은 더 주문하지 않으므로, 그 지갑의 현금은 유통량 안에 있지만 움직이지 않는 돈이다. 따로 집계해 보여 준다.
        long retiredBotFrozenCashUnit = walletRepository.sumBotCashByStatus(BotLifecycleStatus.RETIRED);

        if (mismatches.isEmpty()) {
            log.info("Transaction replay verification completed. transactionCount={}, consistent=true",
                    transactions.size());
        } else {
            log.warn("Transaction replay mismatch detected. transactionCount={}, mismatchCount={}",
                    transactions.size(), mismatches.size());
        }
        return new IntegrityReport(
                mismatches.isEmpty(),
                List.copyOf(mismatches),
                circulatingSupplyUnit,
                totalIssuedUnit,
                totalBurnedUnit,
                mismatchCounts,
                retiredBotFrozenCashUnit);
    }

    /** 재생한 회원별 현금과 실제 지갑의 {@code balance + lockedBalance}를 대조한다. 한쪽에만 있는 회원은 0으로 보고 비교한다. */
    private void compareWallets(Map<Long, Long> expectedByMember, List<String> mismatches,
                                Map<IntegrityMismatchType, Long> mismatchCounts) {
        Map<Long, Long> actualByMember = new HashMap<>();
        for (Wallet wallet : walletRepository.findAll()) {
            actualByMember.put(
                    wallet.getMemberId(),
                    wallet.getBalance() + wallet.getLockedBalance());
        }

        Set<Long> memberIds = new HashSet<>(expectedByMember.keySet());
        memberIds.addAll(actualByMember.keySet());

        for (Long memberId : memberIds) {
            long expected = expectedByMember.getOrDefault(memberId, 0L);
            long actual = actualByMember.getOrDefault(memberId, 0L);
            if (expected != actual) {
                mismatchCounts.merge(IntegrityMismatchType.WALLET_STATE, 1L, Long::sum);
                mismatches.add("wallet memberId=" + memberId
                        + " expected=" + expected + " actual=" + actual);
            }
        }
    }

    /** 재생한 (회원, 선수)별 주식과 실제 보유의 {@code quantity + lockedQuantity}를 대조한다. 국고·발행 계좌는 보유 행이 없어 대상이 아니다. */
    private void compareHoldings(Map<HoldingKey, Long> expectedByHolding, List<String> mismatches,
                                 Map<IntegrityMismatchType, Long> mismatchCounts) {
        Map<HoldingKey, Long> actualByHolding = new HashMap<>();
        for (Holding holding : holdingRepository.findAll()) {
            HoldingKey key = new HoldingKey(holding.getMemberId(), holding.getPlayerId());
            actualByHolding.put(key, holding.getQuantity() + holding.getLockedQuantity());
        }

        Set<HoldingKey> holdingKeys = new HashSet<>(expectedByHolding.keySet());
        holdingKeys.addAll(actualByHolding.keySet());

        for (HoldingKey key : holdingKeys) {
            long expected = expectedByHolding.getOrDefault(key, 0L);
            long actual = actualByHolding.getOrDefault(key, 0L);
            if (expected != actual) {
                mismatchCounts.merge(IntegrityMismatchType.HOLDING_STATE, 1L, Long::sum);
                mismatches.add("holding memberId=" + key.memberId()
                        + " playerId=" + key.playerId()
                        + " expected=" + expected + " actual=" + actual);
            }
        }
    }

    /** 재생 합계용 (회원 ID, 선수 ID) 키. Map 키로 쓰려고 record로 둔다(equals·hashCode가 자동으로 생긴다). */
    private record HoldingKey(Long memberId, Long playerId) {
    }
}
