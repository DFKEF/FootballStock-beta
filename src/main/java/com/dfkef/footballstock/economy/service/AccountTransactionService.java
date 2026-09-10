package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.AccountTransactionResponse;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.global.common.Money;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
@Slf4j
public class AccountTransactionService {

    private final AccountTransactionRepository accountTransactionRepository;
    private final Clock clock;

    /** 내 계좌 원장 조회 범위. */
    public enum TransactionFilter {
        /** 날짜 범위 안의 모든 원장 행. */
        ALL,

        /** 현금이 증가한 원장 행({@code cashDelta > 0}). */
        DEPOSIT,

        /** 현금이 감소한 원장 행({@code cashDelta < 0}). */
        WITHDRAWAL,

        /** 배당 지급 원장 행({@code reason = DIVIDEND}). */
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

    /**
     * 회원 한 명의 계좌 원장을 필터와 UTC 날짜 범위로 조회한다.
     * <p>
     * 입금은 현금 증감이 양수인 행, 출금은 음수인 행이다. 배당은 현금 부호와 관계없이
     * {@link TransactionReason#DIVIDEND}인 행만 고른다. 종료일은 다음 날 UTC 자정 미만으로
     * 바꿔 비교하므로 그 날짜의 마지막 시각까지 포함된다.
     * 시작일과 종료일을 모두 생략하면 오늘부터 최근 1개월을 조회하며, 둘 중 하나만
     * 전달하면 조회 범위가 불완전하므로 거부한다.
     *
     * @param memberId 조회할 회원 ID
     * @param filter 전체·입금·출금·배당 필터
     * @param from 조회 시작 UTC 날짜(포함), 기본 최근 1개월이면 {@code null}
     * @param to 조회 종료 UTC 날짜(포함), 기본 최근 1개월이면 {@code null}
     * @return 조건에 맞는 최신순 계좌 원장
     */
    @Transactional(readOnly = true)
    public List<AccountTransactionResponse> getMyTransactions(
            long memberId,
            TransactionFilter filter,
            LocalDate from,
            LocalDate to
    ) {
        // 날짜를 모두 생략하면 최근 1개월을 적용하고, 한쪽만 전달된 불완전한 범위는 거부한다.
        if ((from == null) != (to == null)) {
            throw new IllegalArgumentException("from and to must be provided together");
        }

        LocalDate effectiveTo = to;
        LocalDate effectiveFrom = from;
        if (from == null) {
            LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
            effectiveTo = today;
            effectiveFrom = today.minusMonths(1);
        }

        // 시작일이 종료일보다 뒤인 잘못된 조회 범위를 거부한다.
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new IllegalArgumentException("from must not be after to");
        }

        // 화면 필터를 원장 사건 종류와 현금 증감 방향 조건으로 바꾼다.
        TransactionReason reason = filter == TransactionFilter.DIVIDEND
                ? TransactionReason.DIVIDEND
                : null;
        int cashDirection = switch (filter) {
            case ALL, DIVIDEND -> 0;
            case DEPOSIT -> 1;
            case WITHDRAWAL -> -1;
        };

        // 양 끝을 포함하는 UTC 날짜 범위를 DB의 [시작 시각, 다음 날 시작 시각)으로 바꾼다.
        Instant fromInclusive = effectiveFrom.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant toExclusive = effectiveTo.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        // 회원·사건 종류·현금 방향·시각 범위에 맞는 원장 행을 최신순으로 조회한다.
        List<AccountTransaction> transactionList =
                accountTransactionRepository.findMyTransactions(
                        memberId,
                        reason,
                        cashDirection,
                        fromInclusive,
                        toExclusive);

        // 내부 금액 단위와 JPA 선수 참조를 현재 트랜잭션 안에서 API 응답값으로 변환한다.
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
        log.debug("Account transaction group recorded. groupId={}, refId={}, entryCount={}",
                groupId, refId, transactionList.size());

        return groupId;
    }
}
