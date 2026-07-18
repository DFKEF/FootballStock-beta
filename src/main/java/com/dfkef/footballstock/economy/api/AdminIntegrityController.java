package com.dfkef.footballstock.economy.api;

import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.service.LedgerReplayVerifier;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** §9.1 — 원장 재생 검증 + 통화량 지표 (D14). "원장 설계의 실용성을 증명하는 데모". */
@RestController
@RequiredArgsConstructor
public class AdminIntegrityController {

    private final LedgerReplayVerifier ledgerReplayVerifier;

    /**
     * @return {@link LedgerReplayVerifier}의 검증 결과
     */
    @GetMapping("/api/admin/integrity")
    public IntegrityReport verify() {
        return ledgerReplayVerifier.verify();
    }
}
