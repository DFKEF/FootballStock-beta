package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.dto.ListingRequest;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ListingService {

    private final PlayerRepository playerRepository;
    private final Es0Calculator es0Calculator;
    private final Clock clock;
    // TODO Week 1: LedgerService 주입 (IPO 원장 기록)

    /**
     * 상장 (IPO, §3.2) — 하나의 @Transactional 안에서:
     *   1. 상장가 = 몸값(€M) × 100 pt, 발행량 10,000주 (market_config)
     *   2. D = 상장가 × 0.2% ÷ E[S]₀ — unit 정밀도, 이후 절대 갱신 금지 (D3)
     *   3. Player INSERT (status=LISTED, botIntensity 기본값)
     *   4. 주식 발행 원장: SHARE_ISSUER → TREASURY 전량 (reason=SHARE_ISSUE, D24)
     *   5. MM 봇 배정: 발행량 30% + 운영 현금 (reason=IPO_ALLOC/MM_FUNDING, §3.5)
     */
    public long listPlayer(ListingRequest request) {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    public void changeBotIntensity(long playerId, String intensity) {
        // TODO Week 1
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
