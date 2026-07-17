package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.repository.LedgerEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * ★★ Week 2의 "첫" 작업 (§6.4 착수 순서) — 체결 엔진보다 먼저.
 * 안전망을 먼저 쳐서 이후 모든 정합성 버그를 "조용한 손상"이 아니라 "즉시 빨간 테스트"로 만든다.
 * 통합 테스트와 관리자 API(GET /api/admin/integrity) 양쪽에서 사용 (§4.3).
 */
@Service
@RequiredArgsConstructor
public class LedgerReplayVerifier {

    private final LedgerEntryRepository ledgerEntryRepository;
    // TODO Week 2: WalletRepository, HoldingRepository 주입

    /**
     * ★ 명세 (§4.3 검증 도구 + §6.3 불변식):
     *   1. 원장 전체를 계정별로 재생(합산) → 기대 잔액·보유량 산출
     *   2. 현재 wallet.balance / holding.quantity와 대조 — 전 계정 일치해야 통과
     *   3. txn_group별 Σcash=0 ∧ Σshare=0 재검증
     *   4. 주식 총량 = SHARE_ISSUER 차변 합 = 발행량 (§6.3-2)
     *   5. 음수 잔액·보유 없음 (§6.3-3)
     *   + 통화량 지표: 유통량·누적 발행·누적 소각 (§3.4 — 회계 균형 ≠ 통화 보존, D24)
     */
    public IntegrityReport verify() {
        throw new UnsupportedOperationException("TODO Week 2 ★ 본인 구현 — 체결 엔진보다 먼저!");
    }
}
