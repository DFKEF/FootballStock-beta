package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.AccountTransaction;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.AccountTransactionResponse;
import com.dfkef.footballstock.economy.dto.AdminReceiptResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import com.dfkef.footballstock.economy.dto.EntryLine;
import com.dfkef.footballstock.economy.repository.AccountTransactionRepository;
import com.dfkef.footballstock.global.common.Money;
import com.dfkef.footballstock.player.domain.Player;
import com.dfkef.footballstock.user.domain.Member;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 돈·주식 이동을 거래 기록으로 남기는 유일한 창구이자, 내 계좌 거래 기록 조회 서비스.
 * <p>
 * <b>기록을 부르는 곳</b> — {@code AuthService}(가입 시드), {@code ListingService}(상장 주식 발행),
 * {@code BotSetupService}(봇 주식·현금 배정), {@code TradeSettler}(체결 대금·수수료), {@code DividendService}(배당),
 * {@code MarketMakerOrderManager}(MM 국고 이관).
 * 지갑·보유는 각 서비스가 도메인 메서드로 바꾸고, 같은 트랜잭션에서 이 서비스로 기록을 남긴다.
 * 기록 없이 지갑·보유만 바뀌면 재생 검사기({@link TransactionReplayVerifier})의 대조에서 드러난다.
 * <p>
 * <b>조회를 부르는 곳</b> — {@code WalletController}({@code GET /api/wallet/transactions}),
 * {@code AdminPlayerController}({@code GET /api/admin/players}).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountTransactionService {

    private final AccountTransactionRepository accountTransactionRepository;
    private final Clock clock;

    /**
     * 조건을 만족하는 거래 기록 행이 있는 경제 사건을 묶음 단위로 조회한다.
     * 먼저 groupId만 페이지 처리하고 그 페이지의 모든 거래 기록 행을 별도 조회한다. 따라서 회원·사건 종류
     * 필터를 사용해도 상대 계좌·수수료 행이 잘리지 않는다. 최신순은 묶음의 최대 거래 기록 ID 기준이다.
     * <p><b>흐름</b>
     * <ol>
     *   <li>페이지·시각 범위를 검사하고, 행 필터로 이번 페이지의 묶음 ID를 정한다.</li>
     *   <li>그 묶음들의 모든 행을 필터 없이 읽어 묶음별로 나눈다.</li>
     *   <li>묶음마다 행을 응답 값으로 바꾸고 현금·주식 변동 합계를 검산한다.</li>
     * </ol>
     * <p><b>호출하는 곳</b>: {@code AdminIntegrityController.getReceipts}({@code GET /api/admin/receipts}).
     *
     * @param memberId 회원 조건, 없으면 null
     * @param playerId 종목 조건, 없으면 null
     * @param reason 사건 종류 조건, 없으면 null
     * @param accountType 계좌 종류 조건, 없으면 null
     * @param from 포함할 시작 시각
     * @param to 제외할 종료 시각
     * @param page 0 기반 페이지
     * @param size 페이지 크기(1~100)
     * @return 전체 묶음 행과 거래 기록 unit 검산 합계
     */
    @Transactional(readOnly = true)
    public AdminReceiptResponse.Receipts getReceipts(
            Long memberId, Long playerId, TransactionReason reason, AccountType accountType,
            Instant from, Instant to, int page, int size) {
        /*
            1단계: 행 필터로 사건의 페이지를 먼저 확정한다.
                  시작·종료 시각을 둘 다 주면 시작이 종료보다 앞이어야 한다
         */
        if (page < 0 || size < 1 || size > 100 || (from != null && to != null && !from.isBefore(to))) {
            throw new IllegalArgumentException("invalid page, size or time range");
        }

        Page<String> groupPage = accountTransactionRepository.findReceiptGroupIds(
                memberId, playerId, reason, accountType, from, to, PageRequest.of(page, size));
        if (groupPage.isEmpty()) {
            return new AdminReceiptResponse.Receipts(List.of(), page, size,
                    groupPage.getTotalElements(), groupPage.getTotalPages());
        }

        /*
            2단계: 확정된 그룹의 모든 행과 필요한 참조를 읽는다. 이 조회에 원래 필터를 다시 넣지 않는다
         */
        List<AccountTransaction> transactionList = accountTransactionRepository.findReceiptLines(groupPage.getContent());

        Map<String, List<AccountTransaction>> transactionMap = transactionList.stream()
                .collect(Collectors.groupingBy(AccountTransaction::getGroupId));

        /*
            3단계: 페이지의 묶음 순서대로 행을 응답 값으로 바꾸고 합계를 검산한다.
                  한 묶음의 현금·주식 변동 합계는 정상이면 0이다
         */
        List<AdminReceiptResponse.Receipt> content = groupPage.getContent().stream().map(groupId -> {
            List<AccountTransaction> lines = transactionMap.get(groupId);
            if (lines == null || lines.isEmpty()) {
                throw new IllegalStateException("receipt lines not found. groupId=" + groupId);
            }

            List<AdminReceiptResponse.Line> responseLines = lines.stream()
                    .map(line -> new AdminReceiptResponse.Line(
                            line.getId(),
                            line.getAccountType().name(),
                            line.getMember() == null ? null : line.getMember().getId(),
                            line.getPlayer() == null ? null : line.getPlayer().getId(),
                            line.getReason().name(),
                            line.getCashDelta(),
                            line.getShareDelta()))
                    .toList();

            // 순수 값으로 변환한 행의 검산은 ORM 경계 밖의 독립적인 계산이다.
            long cashDeltaUnit = responseLines.parallelStream()
                    .mapToLong(AdminReceiptResponse.Line::cashDeltaUnit)
                    .reduce(0L, Math::addExact);
            long shareDelta = responseLines.parallelStream()
                    .mapToLong(AdminReceiptResponse.Line::shareDelta)
                    .reduce(0L, Math::addExact);

            return new AdminReceiptResponse.Receipt(groupId, lines.getFirst().getCreatedAt(),
                    lines.getFirst().getRefId(), cashDeltaUnit, shareDelta, responseLines);
        }).toList();

        return new AdminReceiptResponse.Receipts(content, page, size, groupPage.getTotalElements(), groupPage.getTotalPages());
    }

    /** 선수별 국고 잔여 주식을 거래 기록 합계로 조회한다. */
    @Transactional(readOnly = true)
    public Map<Long, Long> getTreasuryShares(List<Long> playerIdList) {
        if (playerIdList.isEmpty()) {
            return Map.of();
        }
        return accountTransactionRepository
                .findShareBalanceByAccountTypeAndPlayerIdIn(AccountType.TREASURY, playerIdList)
                .stream()
                .collect(Collectors.toMap(
                        AccountTransactionRepository.TreasuryShares::getPlayerId,
                        AccountTransactionRepository.TreasuryShares::getShares));
    }

    /**
     * 선수 한 명의 국고 잔여 주식을 호출자 트랜잭션 안에서 조회한다. 같은 트랜잭션의 미반영 이관도 포함된다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketMakerOrderManager}(선수 락 아래 정합화).
     *
     * @param playerId 선수 ID
     * @return 국고 잔여 주식
     */
    public long getTreasuryShares(long playerId) {
        return accountTransactionRepository
                .findShareBalanceByAccountTypeAndPlayerIdIn(AccountType.TREASURY, List.of(playerId))
                .stream()
                .mapToLong(AccountTransactionRepository.TreasuryShares::getShares)
                .sum();
    }

    /**
     * 국고 주식을 수량 기반 MM 계좌로 옮기는 정식 이전 기록을 남긴다 — 발행도 체결도 아니다.
     * <p>
     * {@code TREASURY −수량}, {@code USER(MM) +수량}, {@code reason=MM_REPLENISH} 한 묶음이다. 국고 잔량을 넘으면
     * 기록하지 않고 예외를 던져 호출자 트랜잭션을 되돌린다. MM 보유 행의 수량은 호출부가 같은 트랜잭션에서 늘린다.
     * <p>
     * <b>호출하는 곳</b> — {@code MarketMakerOrderManager}(현재 게시 계획의 매도 재고 부족분).
     *
     * @param player 종목
     * @param marketMaker 받는 MM 회원
     * @param quantity 이관 수량(양수)
     * @return 발급된 groupId
     */
    public String recordTreasuryTransfer(Player player, Member marketMaker, long quantity) {
        if (quantity <= 0L) {
            throw new IllegalArgumentException("transfer quantity must be positive");
        }
        long treasuryShares = getTreasuryShares(player.getId());
        if (quantity > treasuryShares) {
            throw new IllegalStateException("treasury shares are insufficient. playerId=" + player.getId()
                    + " requested=" + quantity + " treasury=" + treasuryShares);
        }
        return record(null, List.of(
                new EntryLine(TransactionReason.MM_REPLENISH, AccountType.TREASURY, null, player, 0L, -quantity),
                new EntryLine(TransactionReason.MM_REPLENISH, AccountType.USER, marketMaker, player, 0L, quantity)));
    }

    /** 내 계좌 거래 기록 조회 필터 — 화면 탭(전체·입금·출금·배당)과 1:1로 대응한다. */
    public enum TransactionFilter {
        /** 날짜 범위 안의 모든 거래 기록. */
        ALL,

        /** 현금이 늘어난 행({@code cashDelta > 0}) — 매도 대금·배당·시드 등. */
        DEPOSIT,

        /** 현금이 줄어든 행({@code cashDelta < 0}) — 매수 대금·수수료. */
        WITHDRAWAL,

        /** 배당 지급 행({@code reason = DIVIDEND}). */
        DIVIDEND
    }
    /**
     * 회원 한 명의 계좌 거래 기록을 필터와 UTC 날짜 범위로 조회한다.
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
     * @return 조건에 맞는 최신순 계좌 거래 기록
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

        // 화면 필터를 거래 기록의 사건 종류(reason)와 현금 증감 방향(cashDirection) 조건으로 바꾼다.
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

        // 회원·사건 종류·현금 방향·시각 범위에 맞는 거래 기록을 최신순으로 조회한다.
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
     * 하나의 경제 사건을 한 묶음(groupId)의 거래 기록 여러 줄로 저장한다.
     * <p>
     * <b>지키는 규칙</b>
     * <ol>
     *   <li>저장 전에 {@code Σcash_delta = 0}, {@code Σshare_delta = 0}을 검사한다 — 어기면 예외가 나 호출자 트랜잭션까지 롤백된다 (D24)</li>
     *   <li>{@code groupId}는 호출마다 이 서비스가 새로 발급한다(UUID) — 호출자가 정하지 않는다</li>
     *   <li>{@code createdAt}은 {@link Clock}을 한 번만 읽어 묶음 전체가 같은 시각을 쓴다</li>
     *   <li>묶음 안 모든 줄의 {@code refId}는 같다 — 파라미터 하나로 강제된다</li>
     *   <li>{@code reason}은 줄마다 다를 수 있다 — 체결 묶음에는 TRADE 줄과 FEE 줄이 섞인다</li>
     * </ol>
     * 자체 트랜잭션을 열지 않고 호출자의 트랜잭션에 참여한다 — 지갑·보유 변경과 기록이 함께 커밋되거나 함께 롤백돼야 하기 때문이다.
     *
     * @param refId 원본 사건 참조 ({@code trade.id}, {@code dividend_payout.id} 등). 원본이 없는 사건(SEED 등)은 {@code null}
     * @param lines 기록할 줄들 — 합계가 0이어야 한다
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
