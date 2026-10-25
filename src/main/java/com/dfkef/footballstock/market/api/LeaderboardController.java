package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.LeaderboardResponse;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.market.service.LeaderboardService;
import com.dfkef.footballstock.market.service.LeaderboardService.LeaderboardMetric;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 유저와 방향성 봇의 일일 수익률 순위 조회 API (D18).
 * <p>
 * 모든 요청은 {@code LeaderboardService}로 위임한다. {@code includeBots=false}면 방향성 봇도 빼며,
 * 시장조성 봇과 관리자는 값과 관계없이 항상 뺀다.
 */
@RestController
@RequestMapping("/api/leaderboard")
@RequiredArgsConstructor
@Tag(name = "리더보드", description = "회원과 방향성 봇의 일일 수익률 순위")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class LeaderboardController {

    private final LeaderboardService leaderboardService;

    /**
     * 전날 UTC 마감 총자산을 기준으로 계산한 오늘 수익률 순위를 조회한다.
     * @return 시장조성 봇을 제외한 일일 수익률 상위 50명
     */
    @GetMapping("/returns")
    @Operation(summary = "수익률 상위 50명 조회", description = "마지막 평가 시점의 일일 수익률 상위 50명입니다. 봇 제외는 50명 선정 전에 적용하며 시장조성 봇은 항상 제외합니다.")
    public List<LeaderboardResponse> getReturnLeaderboard(
            @RequestParam(defaultValue = "false") boolean includeBots
    ) {
        return leaderboardService.getLeaderboard(LeaderboardMetric.RETURN, includeBots);
    }

    /** 마지막 평가 시점의 오늘 UTC 배당 합계가 큰 순서로 상위 50명을 조회한다. */
    @GetMapping("/dividends")
    @Operation(summary = "배당 상위 50명 조회", description = "마지막 평가 시점의 오늘 배당 상위 50명입니다. 봇 제외는 50명 선정 전에 적용하며 시장조성 봇은 항상 제외합니다.")
    public List<LeaderboardResponse> getDividendLeaderboard(
            @RequestParam(defaultValue = "false") boolean includeBots
    ) {
        return leaderboardService.getLeaderboard(LeaderboardMetric.DIVIDEND, includeBots);
    }

    /** 인증 회원의 수익률 또는 배당 순위를 조회한다. */
    @GetMapping("/me")
    @Operation(summary = "내 순위 조회", description = "metric에 따라 내 수익률 또는 배당 순위를 반환합니다.")
    public LeaderboardResponse getMyRanking(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @RequestParam(defaultValue = "RETURN") LeaderboardMetric metric,
            @RequestParam(defaultValue = "false") boolean includeBots
    ) {
        return leaderboardService.getMyRanking(memberId, metric, includeBots);
    }
}
