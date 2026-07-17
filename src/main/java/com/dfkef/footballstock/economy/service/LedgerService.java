package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.domain.LedgerReason;
import com.dfkef.footballstock.economy.repository.LedgerEntryRepository;
import java.time.Clock;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 돈·주식이 움직이는 모든 곳의 유일한 기록 창구 — 시드·보너스·체결·수수료·배당·IPO 전부 여기로.
 * wallet/holding만 직접 고치고 원장을 안 남기는 코드가 생기면 재생 검사기가 잡아낸다.
 */
@Service
@RequiredArgsConstructor
public class LedgerService {

    private final LedgerEntryRepository ledgerEntryRepository;
    private final Clock clock;

    /** 한 행 명세 — (계정, member?, player?, cashDelta, shareDelta). */
    public record EntryLine(String accountType, Long memberId, Long playerId, long cashDelta, long shareDelta) {
    }

    /**
     * 하나의 경제 사건을 하나의 txn_group으로 기록.
     * TODO Week 2: INSERT 전에 Σcash_delta=0 ∧ Σshare_delta=0 검증 (D24) — 어기면 예외 → 롤백.
     * 호출자의 트랜잭션에 참여한다 (자체 트랜잭션 열지 않음 — 체결과 원장은 한 몸).
     */
    public void record(String txnGroupId, LedgerReason reason, Long refId, List<EntryLine> lines) {
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
