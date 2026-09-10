package com.dfkef.footballstock.economy.api;

import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.economy.service.TransactionReplayVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** §9.1 — 거래 기록 재생 검증 + 통화량 지표 (D14). "거래 기록 설계의 실용성을 증명하는 데모". */
@RestController
@RequiredArgsConstructor
@Tag(name = "관리자 - 무결성", description = "거래 원장 재생과 통화량 무결성 검증")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminIntegrityController {

    private final TransactionReplayVerifier transactionReplayVerifier;

    /**
     * 거래 원장을 재생해 현재 잔액·보유량·통화량과 일치하는지 검사한다.
     *
     * @return {@link TransactionReplayVerifier}의 검증 결과
     */
    @GetMapping("/api/admin/integrity")
    @Operation(summary = "거래·통화량 무결성 검증", description = "거래 기록을 재생해 현재 상태와 비교하고 통화량 보존 여부를 반환합니다.")
    public IntegrityReport verify() {
        return transactionReplayVerifier.verify();
    }
}
