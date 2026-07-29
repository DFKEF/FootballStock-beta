package com.dfkef.footballstock.player.api;

import com.dfkef.footballstock.player.dto.PlayerResponse;
import com.dfkef.footballstock.player.service.PlayerService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 선수(종목) 조회 API (§9.1). */
@RestController
@RequestMapping("/api/players")
@RequiredArgsConstructor
public class PlayerController {

    private final PlayerService playerService;

    /** @return 상장 선수 목록 */
    @GetMapping
    public List<PlayerResponse> getPlayers() {
        return playerService.getPlayers();
    }

    /**
     * @param id 조회할 선수 ID
     * @return 선수 상세
     */
    @GetMapping("/{id}")
    public PlayerResponse getPlayer(@PathVariable long id) {
        return playerService.getPlayer(id);
    }
}
