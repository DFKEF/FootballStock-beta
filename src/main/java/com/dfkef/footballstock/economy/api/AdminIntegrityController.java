package com.dfkef.footballstock.economy.api;

import com.dfkef.footballstock.economy.dto.IntegrityReport;
import com.dfkef.footballstock.economy.domain.AccountType;
import com.dfkef.footballstock.economy.domain.TransactionReason;
import com.dfkef.footballstock.economy.dto.AdminReceiptResponse;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RequestParam;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.economy.service.TransactionReplayVerifier;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 관리자 정합성 검사 API — 거래 기록을 처음부터 다시 합산해 지갑·보유와 맞는지 보고, 통화량 지표를 함께 돌려준다(§9.1, D14).
 * <p>
 * {@code /api/admin/**}라 ADMIN만 호출할 수 있다. 계산은 {@link TransactionReplayVerifier}가 전부 한다.
 */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "관리자 - 무결성", description = "거래 거래 기록 재생과 통화량 무결성 검증")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class AdminIntegrityController {

    private final TransactionReplayVerifier transactionReplayVerifier;
    private final AccountTransactionService accountTransactionService;

    /** 조건에 맞는 경제 사건을 페이지 처리한다. 필터는 그룹 선택에만 쓰고 반환 행은 자르지 않는다. */
    @GetMapping("/api/admin/receipts")
    @Operation(summary = "관리자 영수증 조회")
    public AdminReceiptResponse.Receipts getReceipts(
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) Long playerId,
            @RequestParam(required = false) TransactionReason reason,
            @RequestParam(required = false) AccountType accountType,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return accountTransactionService.getReceipts(memberId, playerId, reason, accountType, from, to, page, size);
    }

    /**
     * 거래 기록을 재생해 현재 잔액·보유량·통화량과 일치하는지 검사한다.
     *
     * @return {@link TransactionReplayVerifier}의 검증 결과
     */
    @GetMapping("/api/admin/integrity")
    @Operation(summary = "거래·통화량 무결성 검증", description = "거래 기록을 재생해 현재 상태와 비교하고 통화량 보존 여부를 반환합니다.")
    public IntegrityReport verify() {
        return transactionReplayVerifier.verify();
    }
}
