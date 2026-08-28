package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.LeaderboardResponse;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 유저와 방향성 봇의 일일 수익률 순위 조회 API (D18). */
@RestController
@RequestMapping("/api/leaderboard")
public class LeaderboardController {

    /**
     * 전날 UTC 마감 총자산을 기준으로 계산한 오늘 수익률 순위를 조회한다.
     * <p>
     * TODO 6단계: {@code LeaderboardService} 구현 후 연결한다.
     *
     * @return 시장조성 봇을 제외한 일일 수익률 순위
     */
    @GetMapping
    public List<LeaderboardResponse> getLeaderboard() {
        throw new UnsupportedOperationException("TODO 6단계");
    }
}
