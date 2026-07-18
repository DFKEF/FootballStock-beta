package com.dfkef.footballstock.user.api;

import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.service.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 내 지갑 조회·저자산 충전 보너스 API (§9.1). */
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

    /**
     * 현재 요청의 인증된 회원 ID를 꺼낸다.
     * <p>
     * TODO Week 1: {@code SecurityContext}에서 꺼내기 ({@code JwtAuthFilter}가 세팅한 값).
     *
     * @return 인증된 회원 ID
     */
    private long currentMemberId() {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
