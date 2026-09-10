package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.dto.IntegrityReport;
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
 * 거래 기록 재생 검사기 — 3단계에서 거래 기록 서비스 다음에 구현한다
 * (§6.4 착수 순서, 체결 엔진보다 먼저).
 * <p>
 * 안전망을 먼저 쳐두면 이후의 모든 정합성 버그가 "조용한 손상"이 아니라
 * "즉시 빨간 테스트"로 드러난다. 통합 테스트와 관리자 API
 * ({@code GET /api/admin/integrity}) 양쪽에서 사용한다 (§4.3).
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
     * 명세 (§4.3 검증 도구 + §6.3 불변식):
     * <ol>
     *   <li>거래 기록 전체를 계좌별로 재생(합산)해 기대 잔액·보유량을 산출한다
     *   <li>현재 상태와 대조한다 — 대조식은 반드시 <b>예약 포함 합계</b>다:
     *       {@code wallet.balance + lockedBalance} / {@code holding.quantity +
     *       lockedQuantity}. 예약은 소유권 이동이 아니라 잠금이므로 거래 기록에
     *       남지 않는다 — 가용 잔액만 대조하면 미체결 주문이 하나만 있어도 오탐이 난다
     *   <li>{@code 거래 그룹}별 {@code Σcash = 0}·{@code Σshare = 0}을 재검증한다
     *   <li>주식 총량이 {@code SHARE_ISSUER} 차변 합(= 발행량)과 같은지 확인한다 (§6.3-2)
     *   <li>음수 잔액·보유가 없는지 확인한다 (§6.3-3)
     * </ol>
     * 추가로 통화량 지표(유통량·누적 발행·누적 소각)도 함께 산출한다
     * (§3.4 — 회계 균형은 통화 보존과 다르다, D24).
     *
     * @return 정합성 판정과 통화량 지표를 담은 보고서
     */
    @Transactional(readOnly = true)
    public IntegrityReport verify() {
        List<AccountTransaction> transactions = accountTransactionRepository.findAll();
        List<String> mismatches = new ArrayList<>();

        Map<String, Long> cashByGroup = new HashMap<>();
        Map<String, Long> sharesByGroup = new HashMap<>();
        Map<Long, Long> cashByMember = new HashMap<>();
        Map<HoldingKey, Long> sharesByHolding = new HashMap<>();
        Map<Long, Long> sharesByPlayer = new HashMap<>();

        long circulatingSupplyUnit = 0L;
        long totalIssuedUnit = 0L;
        long totalBurnedUnit = 0L;

        for (AccountTransaction transaction : transactions) {
            cashByGroup.merge(transaction.getGroupId(), transaction.getCashDelta(), Long::sum);
            sharesByGroup.merge(transaction.getGroupId(), transaction.getShareDelta(), Long::sum);

            if (transaction.getShareDelta() != 0L) {
                if (transaction.getPlayer() == null) {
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
                totalIssuedUnit -= transaction.getCashDelta();
            } else if (accountType == AccountType.FEE_SINK) {
                totalBurnedUnit += transaction.getCashDelta();
            }
        }

        cashByGroup.forEach((groupId, sum) -> {
            if (sum != 0L) {
                mismatches.add("groupId=" + groupId + " cash sum=" + sum);
            }
        });
        sharesByGroup.forEach((groupId, sum) -> {
            if (sum != 0L) {
                mismatches.add("groupId=" + groupId + " share sum=" + sum);
            }
        });
        sharesByPlayer.forEach((playerId, sum) -> {
            if (sum != 0L) {
                mismatches.add("playerId=" + playerId + " share sum=" + sum);
            }
        });

        cashByMember.forEach((memberId, amount) -> {
            if (amount < 0L) {
                mismatches.add("negative replayed wallet memberId=" + memberId + " amount=" + amount);
            }
        });
        sharesByHolding.forEach((key, quantity) -> {
            if (quantity < 0L) {
                mismatches.add("negative replayed holding memberId=" + key.memberId()
                        + " playerId=" + key.playerId() + " quantity=" + quantity);
            }
        });

        compareWallets(cashByMember, mismatches);
        compareHoldings(sharesByHolding, mismatches);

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
                totalBurnedUnit);
    }

    private void compareWallets(Map<Long, Long> expectedByMember, List<String> mismatches) {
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
                mismatches.add("wallet memberId=" + memberId
                        + " expected=" + expected + " actual=" + actual);
            }
        }
    }

    private void compareHoldings(Map<HoldingKey, Long> expectedByHolding, List<String> mismatches) {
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
                mismatches.add("holding memberId=" + key.memberId()
                        + " playerId=" + key.playerId()
                        + " expected=" + expected + " actual=" + actual);
            }
        }
    }

    private record HoldingKey(Long memberId, Long playerId) {
    }
}
