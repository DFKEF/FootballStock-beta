package com.dfkef.footballstock.economy.api;

import com.dfkef.footballstock.economy.dto.LedgerEntryResponse;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ledger")
@RequiredArgsConstructor
public class LedgerController {

    // TODO Week 2: 조회 서비스 주입

    @GetMapping("/my")
    public List<LedgerEntryResponse> getMyLedger() {
        throw new UnsupportedOperationException("TODO Week 2");
    }
}
