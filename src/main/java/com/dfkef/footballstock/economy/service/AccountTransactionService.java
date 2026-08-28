package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.AccountTransactionResponse;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 돈·주식이 움직이는 모든 곳의 유일한 기록 창구.
 * <p>
 * 시드·보너스·체결·수수료·배당·IPO — 전부 이 서비스를 거쳐야 한다. wallet이나
 * holding만 직접 고치고 거래 기록을 남기지 않는 코드가 생기면 재생 검사기
 * ({@link TransactionReplayVerifier})가 잡아낸다.
 */
@Service
@RequiredArgsConstructor
public class AccountTransactionService {

    private final AccountTransactionRepository accountTransactionRepository;
    private final Clock clock;

    /** 내 계좌 원장 조회 범위. */
    public enum TransactionFilter {
        ALL,
        DIVIDEND
    }

    /**
     * 거래 기록 한 행의 명세.
     * <p>
     * {@code reason}이 그룹이 아니라 행에 있는 이유: 한 그룹 안에 TRADE 행과 FEE 행이
     * 섞인다 ({@code TradeSettler} 명세 — 수수료가 같은 그룹에 있어야 합이 0이 된다).
     * 그룹 단위 파라미터로는 이 혼합을 표현할 수 없다.
     *
     * @param reason      이 행의 사건 종류 — 같은 그룹 안에서 행마다 다를 수 있다
     * @param accountType 계좌 종류 ({@code USER}/{@code TREASURY}/{@code FEE_SINK} 등)
     * @param member      회원 계좌면 회원 참조, 아니면 {@code null}
     * @param player      특정 선수와 연관된 행이면 선수 참조, 아니면 {@code null}
     * @param cashDelta   현금 증감(unit)
     * @param shareDelta  주식 증감(주)
     */
    public record EntryLine(TransactionReason reason, AccountType accountType, Member member, Player player,
                            long cashDelta, long shareDelta) {
    }

    /**
     * 회원 한 명의 계좌 원장을 최신순으로 조회한다.
     *
     * @param memberId 조회할 회원 ID
     * @param filter 전체 원장 또는 배당 원장 필터
     * @return 화면에 표시할 계좌 원장 목록
     */
    @Transactional(readOnly = true)
    public List<AccountTransactionResponse> getMyTransactions(
            long memberId,
            TransactionFilter filter
    ) {
        List<AccountTransaction> transactionList = switch (filter) {
            case ALL -> accountTransactionRepository.findByMemberIdOrderByIdDesc(memberId);
            case DIVIDEND -> accountTransactionRepository.findByMemberIdAndReasonOrderByIdDesc(
                    memberId,
                    TransactionReason.DIVIDEND);
        };

        // JPA 관리 엔티티와 선수 참조는 현재 트랜잭션 스레드에서 응답으로 변환한다.
        return transactionList.stream()
                .map(transaction -> new AccountTransactionResponse(
                        transaction.getGroupId(),
                        transaction.getReason().name(),
                        Money.unitToPtFloor(transaction.getCashDelta()),
                        transaction.getShareDelta(),
                        transaction.getPlayer() == null ? null : transaction.getPlayer().getId(),
                        transaction.getCreatedAt()))
                .toList();
    }

    /**
     * 하나의 경제 사건을 하나의 {@code 거래 그룹}으로 기록한다.
     * <p>
     * 구현이 지켜야 할 불변식 (TODO 3단계):
     * <ol>
     *   <li>{@code groupId}는 호출마다 이 서비스가 새로 발급한다 — 호출자가 정하지 않는다</li>
     *   <li>{@code createdAt}은 {@link Clock}을 1회만 읽어 그룹 전체 행이 공유한다</li>
     *   <li>그룹 내 모든 행의 {@code refId}는 동일하다 — 파라미터 하나로 강제된다</li>
     *   <li>INSERT 전에 {@code Σcash_delta = 0}, {@code Σshare_delta = 0} 검증 —
     *       어기면 예외를 던져 롤백시킨다 (D24)</li>
     *   <li>{@code reason}은 행별 값이다 — 체결 그룹은 TRADE 행과 FEE 행이 섞인다</li>
     * </ol>
     * 이 메서드는 호출자의 트랜잭션에 참여한다(자체 트랜잭션을 열지 않는다) —
     * 체결과 거래 기록은 한 몸이어야 하기 때문이다.
     *
     * @param refId 원본 사건 참조 ({@code trade.id}, {@code dividend_payout.id} 등).
     *              원본이 없는 사건(SEED 등)은 {@code null}
     * @param lines 기록할 행들 — 합계가 0이어야 한다
     * @return 발급된 groupId
     */
    public String record(Long refId, List<EntryLine> lines) {

        long totalCashDelta = lines.stream().mapToLong(EntryLine::cashDelta).sum();
        long totalShareDelta = lines.stream().mapToLong(EntryLine::shareDelta).sum();

        if(totalCashDelta != 0 || totalShareDelta != 0) {
            throw new IllegalArgumentException("totalCashDelta != 0 || totalShareDelta != 0");
        }

        String groupId = UUID.randomUUID().toString();
        Instant now = clock.instant();

        List<AccountTransaction> transactionList = lines.stream()
                .map(entry -> AccountTransaction.builder()
                        .groupId(groupId)
                        .accountType(entry.accountType())
                        .member(entry.member())
                        .player(entry.player())
                        .cashDelta(entry.cashDelta())
                        .shareDelta(entry.shareDelta())
                        .reason(entry.reason())
                        .refId(refId)
                        .createdAt(now)
                        .build())
                .toList();

        accountTransactionRepository.saveAll(transactionList);

        return groupId;
    }
}
