package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.LedgerReason;
import com.dfkef.footballstock.economy.repository.LedgerEntryRepository;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 돈·주식이 움직이는 모든 곳의 유일한 기록 창구.
 * <p>
 * 시드·보너스·체결·수수료·배당·IPO — 전부 이 서비스를 거쳐야 한다. wallet이나
 * holding만 직접 고치고 원장을 남기지 않는 코드가 생기면 재생 검사기
 * ({@link LedgerReplayVerifier})가 잡아낸다.
 */
@Service
@RequiredArgsConstructor
public class LedgerService {

    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    /**
     * 원장 한 행의 명세.
     *
     * @param accountType 계정 종류 ({@code USER}/{@code TREASURY}/{@code FEE_SINK} 등)
     * @param memberId    회원 계정이면 회원 ID, 아니면 {@code null}
     * @param playerId    특정 선수와 연관된 행이면 선수 ID, 아니면 {@code null}
     * @param cashDelta   현금 증감(unit)
     * @param shareDelta  주식 증감(주)
     */
    public record EntryLine(String accountType, Long memberId, Long playerId, long cashDelta, long shareDelta) {
    }

    /**
     * 하나의 경제 사건을 하나의 {@code txn_group}으로 기록한다.
     * <p>
     * TODO Week 2: INSERT 전에 {@code Σcash_delta = 0}이고 {@code Σshare_delta = 0}인지
     * 검증할 것 (D24) — 어기면 예외를 던져 롤백시킨다. 이 메서드는 호출자의 트랜잭션에
     * 참여한다(자체 트랜잭션을 열지 않는다) — 체결과 원장 기록은 한 몸이어야 하기 때문이다.
     *
     * @param txnGroupId 이 사건을 묶는 그룹 ID
     * @param reason     사건 종류
     * @param refId      원본 사건 참조 (trade.id, dividend_payout.id 등)
     * @param lines      기록할 행들 — 합계가 0이어야 한다
     */
    public void record(String txnGroupId, LedgerReason reason, Long refId, List<EntryLine> lines) {
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
