package com.dfkef.footballstock.economy.api;

import com.dfkef.footballstock.economy.dto.AccountTransactionResponse;
import java.util.List;

import com.dfkef.footballstock.economy.service.AccountTransactionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 내 거래 기록 조회 API (§9.1). */
@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
public class AccountTransactionController {

    private final AccountTransactionService accountTransactionService;

    /**
     * 내 거래 기록을 조회한다.
     * <p>
     * TODO 6단계: 구현.
     *
     * @return 내 거래 기록 목록
     */
    @GetMapping("/my")
    public List<AccountTransactionResponse> getMyTransactions() {

        Long memberId = null;
        throw new UnsupportedOperationException("TODO 6단계");
    }
}
