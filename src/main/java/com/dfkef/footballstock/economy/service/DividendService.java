package com.dfkef.footballstock.economy.service;

import com.dfkef.footballstock.economy.repository.DividendEntitlementRepository;
import com.dfkef.footballstock.economy.repository.DividendPayoutRepository;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DividendService {

    private final PlayerRepository playerRepository;
    private final DividendEntitlementRepository entitlementRepository;
    private final DividendPayoutRepository payoutRepository;
    private final StatScoreCalculator statScoreCalculator;
    private final Clock clock;
    // TODO Week 3: HoldingRepository, LedgerService, MarketConfigService 주입

    /**
     * FT 수신 시 (D23) — @Transactional:
     *   1. player 행 FOR UPDATE ← 체결과 같은 락 (D21 — 체결 중 보유량과 스냅샷 경합 차단)
     *   2. 그 시점 보유자 스냅샷 → dividend_entitlement INSERT (국고 제외)
     */
    public void onFullTime(long fixtureId, long playerId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }

    /**
     * 정정 유예 경과 후 정산 — @Transactional:
     *   1. existsByFixtureIdAndPlayerId → 이미 정산이면 스킵 (멱등, §5)
     *   2. 유효 이벤트 집합(supersede 말단)으로 S 계산
     *   3. 주당 배당 = S × D × w(MVP 1.0) — unit 내림, 선수·경기당 1회 확정 (D22)
     *   4. 스냅샷 보유자에게 × 보유량 지급 — DIVIDEND_POOL 발행 (D14), 잔차는 풀 귀속
     *   5. dividend_payout INSERT + 원장 기록
     * 유예 종료 후 도착한 정정은 지급 미반영 — 이벤트 기록만 (D23).
     */
    public void settle(long fixtureId, long playerId) {
        throw new UnsupportedOperationException("TODO Week 3");
    }
}
