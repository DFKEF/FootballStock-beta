package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PlayerService {

    private final PlayerRepository playerRepository;

    public List<PlayerResponse> getPlayers() {
        // TODO Week 1: 목록 + 최근 체결가(trade에서) → 시가총액 €M 환산 (§9.2)
        throw new UnsupportedOperationException("TODO Week 1");
    }

    public PlayerResponse getPlayer(long playerId) {
        // TODO Week 1
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
