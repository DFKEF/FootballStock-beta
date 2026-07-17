package com.dfkef.footballstock.user.service;

import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.repository.WalletRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class WalletService {

    private final WalletRepository walletRepository;
    private final Clock clock;

    public WalletResponse getWallet(long memberId) {
        // TODO Week 1: 조회 → unit을 pt로 변환해 응답 (Money)
        throw new UnsupportedOperationException("TODO Week 1");
    }

    /**
     * D15/D25 저자산 충전 보너스 — 총자산(현금+보유 시가평가) < 20,000pt일 때 일 1회 20,000pt까지 충전.
     * ⚠ 시가평가에 최근 체결가가 필요 → market 조회 의존. 마지막 수령일 검사에 clock 사용.
     */
    public void claimDailyBonus(long memberId) {
        // TODO Week 1: 자격 검사 → BONUS_NOT_ELIGIBLE / LedgerService.record(reason=DAILY_BONUS)
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
