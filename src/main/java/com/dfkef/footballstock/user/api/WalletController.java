package com.dfkef.footballstock.user.api;

import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/wallet")
@RequiredArgsConstructor
public class WalletController {

    private final WalletService walletService;

    @GetMapping
    public WalletResponse getMyWallet() {
        long memberId = currentMemberId();
        return walletService.getWallet(memberId);
    }

    @PostMapping("/bonus")
    public void claimDailyBonus() {
        walletService.claimDailyBonus(currentMemberId());
    }

    private long currentMemberId() {
        // TODO Week 1: SecurityContext에서 꺼내기 (JwtAuthFilter가 세팅)
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
