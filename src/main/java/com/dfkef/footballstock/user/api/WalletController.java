package com.dfkef.footballstock.user.api;

import com.dfkef.footballstock.economy.dto.AccountTransactionResponse;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.economy.service.AccountTransactionService;
import com.dfkef.footballstock.global.common.MarketConfigService;
import com.dfkef.footballstock.user.dto.WalletResponse;
import com.dfkef.footballstock.user.service.WalletService;
import lombok.RequiredArgsConstructor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 내 지갑 잔액·계좌 거래 기록·총자산 추이와 저자산 충전 보너스 API({@code /api/wallet}).
 * <p>
 * 잔액·추이·보너스는 {@code WalletService}, 거래 기록은 {@code AccountTransactionService},
 * 보너스 기준선은 {@code MarketConfigService}에 그대로 위임한다. 모든 요청은 로그인이 필요하다.
 */
@RestController
@RequestMapping("/api/wallet")
@RequiredArgsConstructor
@Tag(name = "지갑", description = "내 잔고·계좌 거래 기록·자산 추이와 저자산 보너스")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class WalletController {

    private final WalletService walletService;
    private final AccountTransactionService transactionService;
    private final MarketConfigService marketConfigService;

    /**
     * 현재 사용 가능한 잔액과 주문에 예약된 잔액을 조회한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @return 내 지갑 잔액(pt)
     */
    @GetMapping
    @Operation(summary = "내 현재 잔고 조회", description = "사용 가능한 잔액과 주문에 예약된 잔액을 반환합니다.")
    public WalletResponse getMyWallet(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        return walletService.getWallet(memberId);
    }

    /**
     * 내 계좌 거래 기록을 조회한다.
     * <p>
     * {@code from}과 {@code to}는 UTC 날짜이며 양 끝 날짜를 모두 포함한다.
     * 둘 다 생략하면 최근 1개월을 조회하고, 둘 중 하나만 전달하면 요청을 거부한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param filter 전체·입금·출금·배당 필터
     * @param from 조회 시작일(포함)
     * @param to 조회 종료일(포함)
     * @return 조건에 맞는 최신순 계좌 거래 기록
     */
    @GetMapping("/transactions")
    @Operation(summary = "내 계좌 기록 조회", description = "전체·입금·출금·배당 필터와 UTC 날짜 범위를 지원하며 기간 생략 시 최근 1개월을 조회합니다.")
    public List<AccountTransactionResponse> getMyTransactions(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @RequestParam(defaultValue = "ALL")
                AccountTransactionService.TransactionFilter filter,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                LocalDate to
    ) {
        return transactionService.getMyTransactions(memberId, filter, from, to);
    }

    /**
     * 예약 자산을 포함한 UTC 일별 마감 총자산 추이를 조회한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param range 1주·1개월·전체 조회 범위
     * @return 날짜 오름차순 총자산 추이
     */
    @GetMapping("/history")
    @Operation(summary = "내 자산 추이 조회", description = "예약 자산을 포함한 UTC 일별 마감 총자산을 1주·1개월·전체 범위로 반환합니다.")
    public List<WalletResponse.AssetHistoryPoint> getMyAssetHistory(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @RequestParam(defaultValue = "MONTH_1") WalletResponse.AssetHistoryRange range
    ) {
        return walletService.getAssetHistory(memberId, range);
    }

    /**
     * 저자산 충전 보너스가 보장하는 총자산 기준선을 조회한다.
     *
     * @return 보너스 기준 총자산(pt)
     */
    @GetMapping("/bonus")
    @Operation(summary = "일일 보너스 기준선 조회", description = "저자산 충전 보너스가 보장하는 총자산 기준선을 pt 단위로 반환합니다.")
    public long getDailyBonusThreshold() {
        return marketConfigService.getDailyBonusThresholdPt();
    }

    /**
     * 저자산 충전 보너스를 요청한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     */
    @PostMapping("/bonus")
    @Operation(summary = "일일 보너스 수령", description = "조건을 충족한 회원의 총자산을 설정된 기준선까지 충전합니다.")
    public void claimDailyBonus(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId
    ) {
        walletService.claimDailyBonus(memberId);
    }
}
