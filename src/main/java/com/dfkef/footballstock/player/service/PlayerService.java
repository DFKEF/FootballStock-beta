package com.dfkef.footballstock.player.service;

import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.repository.PlayerRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 선수(종목) 조회를 담당한다. */
@Service
@RequiredArgsConstructor
public class PlayerService {

    private final PlayerRepository playerRepository;

    /**
     * 선수 목록을 조회한다.
     * <p>
     * TODO Week 1: 목록 + 최근 체결가(trade에서) → 시가총액 €M 환산 (§9.2).
     *
     * @return 전 선수 목록
     */
    public List<PlayerResponse> getPlayers() {
        throw new UnsupportedOperationException("TODO Week 1");
    }

    /**
     * 선수 상세를 조회한다.
     * <p>
     * TODO Week 1: 구현.
     *
     * @param playerId 조회할 선수 ID
     * @return 선수 상세
     */
    public PlayerResponse getPlayer(long playerId) {
        throw new UnsupportedOperationException("TODO Week 1");
    }
}
