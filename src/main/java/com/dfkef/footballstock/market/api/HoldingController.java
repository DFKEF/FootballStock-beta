package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.HoldingQueryResponse;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.market.service.HoldingQueryService;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 내 보유 종목과 평가 결과 조회 API. 모든 요청은 {@code HoldingQueryService}로 위임한다. */
@RestController
@RequestMapping("/api/holdings")
@RequiredArgsConstructor
@Tag(name = "보유 종목", description = "내 보유 종목 평가와 오늘 경기 조회")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class HoldingController {

    private final HoldingQueryService holdingQueryService;

    /**
     * 내 보유 종목과 전체 평가금액·평가손익 합계를 조회한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @return 선수별 보유 수량·평단·평가손익과 전체 평가 합계
     */
    @GetMapping
    @Operation(summary = "내 전체 보유 조회", description = "종목별 선수 사진·팀·포지션과 수량·평단·현재가·평가손익, 포트폴리오 전체 합계를 반환합니다.")
    public HoldingQueryResponse.Portfolio getMyPortfolio(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        // 보유 종목별 평가 결과와 포트폴리오 전체 합계를 한 응답으로 조회한다.
        return holdingQueryService.getMyPortfolio(memberId);
    }

    /**
     * 내 보유 목록에서 선수 한 명의 평단·수량·누적 배당을 조회한다.
     * 현재 보유 수량과 예약 수량의 합이 0이면 보유 상세로 노출하지 않는다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param playerId 조회할 선수 ID
     * @return 해당 선수의 보유 상세
     */
    @GetMapping("/{playerId}")
    @Operation(summary = "내 보유 종목 상세 조회", description = "선수 사진·팀·포지션과 보유 수량·평단·평가금액·평가손익·누적 배당을 반환합니다.")
    public HoldingQueryResponse.Holding getMyHolding(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long playerId
    ) {
        // 인증 회원이 현재 보유한 선수 한 명의 평가 결과만 조회한다.
        return holdingQueryService.getMyHolding(memberId, playerId);
    }

    /**
     * UTC 기준 오늘 경기가 있는 내 보유 선수를 경기 단위로 묶어 조회한다.
     * 같은 경기에 보유 선수가 여러 명이면 한 경기 안의 선수 목록으로 반환한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @return 킥오프 시각 순 오늘 경기 목록
     */
    @GetMapping("/today-fixture")
    @Operation(summary = "오늘 경기 보유 종목 조회", description = "UTC 기준 오늘 경기가 있는 보유 선수를 경기 단위로 묶어 반환합니다.")
    public List<HoldingQueryResponse.TodayFixture> getTodayHoldingFixtures(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        // 오늘 경기 카드에 필요한 경기 정보와 내 보유 선수를 함께 조회한다.
        return holdingQueryService.getTodayHoldingFixtures(memberId);
    }
}
