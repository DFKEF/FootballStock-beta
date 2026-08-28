package com.dfkef.footballstock.market.api;

import com.dfkef.footballstock.market.dto.OrderRequest;
import com.dfkef.footballstock.market.dto.OrderResponse;
import com.dfkef.footballstock.market.domain.OrderStatus;
import com.dfkef.footballstock.market.service.OrderService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 주문 접수·취소·조회 API (§9.1). */
@RestController
@RequestMapping("/api/orders")
@RequiredArgsConstructor
public class OrderController {

    private final OrderService orderService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderResponse placeOrder(@Valid @RequestBody OrderRequest request) {
        return orderService.placeOrder(currentMemberId(), request);
    }

    @DeleteMapping("/{id}")
    public void cancelOrder(@PathVariable long id) {
        orderService.cancelOrder(currentMemberId(), id);
    }

    @GetMapping("/my")
    public List<OrderResponse> getMyOrders(
            @RequestParam(name = "status", required = false) List<OrderStatus> statusList
    ) {
        return orderService.getMyOrders(currentMemberId(), statusList);
    }

    /**
     * 현재 요청의 인증된 회원 ID를 꺼낸다.
     * <p>
     * TODO 7단계: {@code SecurityContext}에서 꺼내기.
     *
     * @return 인증된 회원 ID
     */
    private long currentMemberId() {
        throw new UnsupportedOperationException("TODO 7단계");
    }
}
