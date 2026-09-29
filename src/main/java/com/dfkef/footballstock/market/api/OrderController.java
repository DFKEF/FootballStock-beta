package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.global.config.OpenApiConfig;
import com.dfkef.footballstock.market.dto.OrderModifyRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.service.OrderService;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 주문 접수·취소·조회 API (§9.1).
 * <p>
 * 모든 요청은 {@code OrderService}로 위임한다. 봇도 같은 {@code OrderService} 경로로 주문한다(D9).
 */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
@Tag(name = "주문", description = "지정가 주문 접수·조회·수정·취소와 관리자 전체 조회")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH)
public class OrderController {

    private final OrderService orderService;

    /**
     * 인증 회원의 신규 지정가 주문을 접수한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param request 선수·매수/매도·가격·수량
     * @return 접수 직후 주문 상태
     */
    @PostMapping("/post")
    @Operation(summary = "주문 접수", description = "인증 회원의 지정가 매수 또는 매도 주문을 접수하고 즉시 매칭합니다.")
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse placeOrder(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @Valid @RequestBody OrderRequest request
    ) {
        return orderService.placeOrder(memberId, request);
    }

    /**
     * 내 주문을 상태 조건에 따라 최신순으로 조회한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param statusList 조회할 주문 상태. 생략하면 전체
     * @return 내 주문 목록
     */
    @GetMapping("/my")
    @Operation(summary = "내 주문 목록 조회", description = "status를 생략하면 전체 주문을, 전달하면 해당 상태의 주문만 선수·방향·가격·수량·접수 시각과 함께 최신순으로 조회합니다.")
    public List<OrderResponse> getMyOrders(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @RequestParam(name = "status", required = false) List<OrderStatus> statusList
    ) {
        return orderService.getMyOrders(memberId, statusList);
    }

    /**
     * 주문 한 건을 조회한다. 일반 회원은 본인 주문만, 관리자는 모든 주문을 조회할 수 있다.
     *
     * @param id 조회할 주문 ID
     * @param authentication JWT 필터가 만든 인증 정보
     * @return 주문 상태·체결 수량·잔량
     */
    @GetMapping("/{id}")
    @Operation(summary = "주문 상세 조회", description = "일반 회원은 본인 주문만, 관리자는 모든 회원의 주문을 조회할 수 있습니다.")
    public OrderResponse getOrder(
            @PathVariable long id,
            @Parameter(hidden = true) Authentication authentication
    ) {
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
        if (admin) {
            return orderService.getOrderById(id);
        }

        // JwtAuthFilter가 principal에 회원 ID(숫자)를 넣어 둔다.
        long memberId = ((Number) authentication.getPrincipal()).longValue();
        return orderService.getMyOrderById(memberId, id);
    }

    /**
     * 기존 주문을 취소하고 같은 트랜잭션에서 새 요청으로 다시 접수한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param id 수정할 기존 주문 ID
     * @param request 새 가격·수량
     * @return 새로 접수된 주문
     */
    @PatchMapping("/{id}")
    @Operation(summary = "주문 수정", description = "기존 주문을 취소한 뒤 같은 종목·방향으로 새 가격과 수량을 재접수합니다.")
    public OrderResponse modifyOrder(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long id,
            @Valid @RequestBody OrderModifyRequest request
    ) {
        return orderService.modifyOrder(memberId, id, request);
    }

    /**
     * 내 활성 주문을 취소하고 남은 예약 자산을 해제한다.
     *
     * @param memberId JWT에서 확인한 회원 ID
     * @param id 취소할 주문 ID
     */
    @DeleteMapping("/{id}")
    @Operation(summary = "주문 취소", description = "내 활성 주문을 취소하고 남은 현금 또는 보유 수량 예약을 해제합니다.")
    public void cancelOrder(
            @Parameter(hidden = true) @AuthenticationPrincipal long memberId,
            @PathVariable long id
    ) {
        orderService.cancelOrder(memberId, id);
    }

    /**
     * 관리자가 모든 회원과 봇의 주문을 조회한다.
     *
     * @return 전체 주문 목록
     */
    @GetMapping
    @Operation(summary = "전체 주문 조회", description = "관리자가 사용자와 봇을 포함한 모든 주문을 조회합니다.")
    @PreAuthorize("hasRole('ADMIN')")
    public List<OrderResponse> getAllOrders() {
        return orderService.getAllOrders();
    }
}
