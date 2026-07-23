package com.dfkef.footballstock.economy.api;

import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.service.TransactionReplayVerifier;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** §9.1 — 거래 기록 재생 검증 + 통화량 지표 (D14). "거래 기록 설계의 실용성을 증명하는 데모". */
@RestController
@RequiredArgsConstructor
public class AdminIntegrityController {

    private final TransactionReplayVerifier transactionReplayVerifier;

    /**
     * @return {@link TransactionReplayVerifier}의 검증 결과
     */
    @GetMapping("/api/admin/integrity")
    public IntegrityReport verify() {
        return transactionReplayVerifier.verify();
    }
}
