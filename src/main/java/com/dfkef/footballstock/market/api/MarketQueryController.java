package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.domain.CandleInterval;
import com.dfkef.footballstock.market.dto.ChartResponse;
import com.dfkef.footballstock.market.dto.OrderbookResponse;
import com.dfkef.footballstock.market.dto.TradeResponse;
import com.dfkef.footballstock.market.dto.AdminTradeResponse;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import com.dfkef.footballstock.market.service.ChartQueryService;
import com.dfkef.footballstock.market.service.MarketQueryService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 선수별 호가·최근 체결·차트와 현재 시장 수수료율 조회 API.
 * <p>
 * 호가·체결·수수료는 {@code MarketQueryService}, 차트는 {@code ChartQueryService}로 위임한다.
 */
@RestController
@RequiredArgsConstructor
@Validated
@Tag(name = "시장 조회", description = "선수별 호가·체결·차트와 현재 수수료율 조회")
public class MarketQueryController {

    private final MarketQueryService marketQueryService;
    private final ChartQueryService chartQueryService;
    private final Clock clock;

    /** 종목·참여 회원·ISO 시각 범위로 최신 체결을 조회한다. 종료 시각은 포함하지 않는다. */
    @GetMapping("/api/admin/trades")
    @Operation(summary = "관리자 체결 조회")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
    public AdminTradeResponse.Trades getTrades(
            @RequestParam(required = false) Long playerId,
            @RequestParam(required = false) Long memberId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return marketQueryService.getAdminTrades(playerId, memberId, from, to, page, size);
    }

    /**
     * 선수 한 명의 상위 매수·매도 호가를 조회한다.
     *
     * @param id 조회할 선수 ID
     * @param N 매수·매도에서 각각 조회할 최대 가격 단계 수
     * @return 체결 우선순서로 정렬된 호가
     */
    @GetMapping("/api/players/{id}/orderbook")
    @Operation(summary = "호가창 조회", description = "선수의 매수·매도 호가를 가격 단계별로 집계해 체결 우선순서로 반환합니다.")
    public OrderbookResponse getOrderBook(@PathVariable long id, @RequestParam(defaultValue = "5") long N) {
        return marketQueryService.getOrderBook(id, N);
    }

    /**
     * 선수 한 명의 최근 체결 이력을 조회한다.
     *
     * @param id 조회할 선수 ID
     * @return 최신 체결부터 정렬된 체결 목록
     */
    @GetMapping("/api/players/{id}/trades")
    @Operation(summary = "최근 체결 조회", description = "선수의 최근 체결 내역을 최신순으로 반환합니다.")
    public List<TradeResponse> getRecentTrades(@PathVariable long id) {
        return marketQueryService.getRecentTrades(id);
    }

    /** 시세판과 포트폴리오 미니 그래프용 상장가·최근 일봉·현재가를 한 번에 조회한다. */
    @GetMapping("/api/players/sparklines")
    @Operation(summary = "선수 스파크라인 조회", description = "여러 선수의 상장가·최근 확정 일봉·현재가를 시간순으로 최대 12개씩 반환합니다.")
    public List<ChartResponse.Sparkline> getSparklines(
            @RequestParam(name = "ids") List<Long> playerIds
    ) {
        return chartQueryService.getSparklines(playerIds);
    }

    /**
     * 현재 주문에 적용되는 시장 수수료율을 조회한다.
     *
     * @return 현재 수수료율(bp). {@code 25 = 0.25%}
     */
    @GetMapping("/api/market/commission")
    @Operation(summary = "현재 수수료율 조회", description = "신규 주문에 적용할 현재 수수료율을 basis point 단위로 반환합니다.")
    public int getFeeRateBp() {
        return marketQueryService.getFeeRateBp();
    }

    /*
        차트
     */

    /**
     * 선택한 봉 굵기에 대응하는 기본 기간의 차트를 조회한다.
     * 1분봉은 최근 1일, 15분봉은 최근 1주, 1시간봉은 최근 3개월,
     * 일봉은 최근 1년, 주봉은 전체 기간을 반환한다.
     *
     * @param id 조회할 선수 ID
     * @param interval 조회할 봉 굵기
     * @return DB 확정 봉과 메모리 수정 가능 1분봉
     */
    @GetMapping("/api/players/{id}/chart")
    @Operation(summary = "가격 차트 조회", description = "선택한 봉 간격과 기간에 맞춰 DB 확정 봉과 메모리 최근 봉을 함께 반환합니다.")
    public ChartResponse getChartInfo(
            @PathVariable long id,
            @RequestParam CandleInterval interval
    ) {
        Instant to = clock.instant();
        ZonedDateTime utcNow = to.atZone(ZoneOffset.UTC);

        // 봉 굵기에 대응하는 화면 기본 기간의 시작 시각을 정한다.
        Instant from = switch (interval) {
            case MIN_1 -> utcNow.minusDays(1L).toInstant();
            case MIN_15 -> utcNow.minusWeeks(1L).toInstant();
            case HOUR_1 -> utcNow.minusMonths(3L).toInstant();
            case DAY_1 -> utcNow.minusYears(1L).toInstant();
            case WEEK_1 -> Instant.EPOCH;
        };

        return chartQueryService.getChart(id, interval, from, to);
    }

}
